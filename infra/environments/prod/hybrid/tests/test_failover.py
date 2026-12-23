import importlib.util
import json
import os
import sys
import types
import unittest
from copy import deepcopy
from datetime import datetime, timedelta, timezone
from pathlib import Path
from unittest.mock import Mock, patch


SOURCE = Path(__file__).parents[1] / "lambda" / "failover.py"
ENVIRONMENT = {
    "ALARM_ARNS": "alarm,eks-down",
    "EKS_DOWN_ALARM_ARN": "eks-down",
    "ALERTS_TOPIC_ARN": "alerts",
    "TOPIC_ARN": "topic",
    "RULE_ARN": "rule",
    "EKS_TG_ARN": "eks",
    "ONPREM_TG_ARN": "onprem",
}


class FailoverTest(unittest.TestCase):
    def setUp(self):
        self.elb = Mock()
        self.sns = Mock()
        boto3 = types.ModuleType("boto3")
        boto3.client = Mock(side_effect={"elbv2": self.elb, "sns": self.sns}.__getitem__)
        spec = importlib.util.spec_from_file_location("failover", SOURCE)
        self.failover = importlib.util.module_from_spec(spec)
        with patch.dict(sys.modules, {"boto3": boto3}):
            spec.loader.exec_module(self.failover)

        self.env = patch.dict(os.environ, ENVIRONMENT)
        self.env.start()
        self.addCleanup(self.env.stop)
        self.actions = [
            {
                "Type": "forward",
                "Order": 1,
                "ForwardConfig": {
                    "TargetGroups": [
                        {"TargetGroupArn": "onprem", "Weight": 0},
                        {"TargetGroupArn": "eks", "Weight": 100},
                    ],
                    "TargetGroupStickinessConfig": {"Enabled": False},
                },
            }
        ]
        self.elb.describe_rules.return_value = {"Rules": [{"Actions": self.actions}]}
        self.elb.describe_target_health.return_value = {
            "TargetHealthDescriptions": [{"TargetHealth": {"State": "healthy"}}]
        }

    def event(self, **overrides):
        alarm = {
            "AlarmArn": "alarm",
            "NewStateValue": "ALARM",
            "StateChangeTime": datetime.now(timezone.utc).isoformat(),
        }
        alarm.update(overrides)
        return {
            "Records": [{"Sns": {"TopicArn": "topic", "Message": json.dumps(alarm)}}]
        }

    def test_alarm_switches_to_healthy_onprem_and_preserves_other_configuration(self):
        expected = deepcopy(self.actions)
        expected[0]["ForwardConfig"]["TargetGroups"][0]["Weight"] = 100
        expected[0]["ForwardConfig"]["TargetGroups"][1]["Weight"] = 0

        self.failover.lambda_handler(self.event(), None)

        self.elb.modify_rule.assert_called_once_with(RuleArn="rule", Actions=expected)
        self.elb.describe_rules.assert_called_once_with(RuleArns=["rule"])
        self.sns.publish.assert_not_called()

    def test_eks_down_publishes_success_after_describe_rules_confirms_switch(self):
        switched_actions = deepcopy(self.actions)
        groups = switched_actions[0]["ForwardConfig"]["TargetGroups"]
        groups[0]["Weight"] = 100
        groups[1]["Weight"] = 0
        self.elb.describe_rules.side_effect = [
            {"Rules": [{"Actions": self.actions}]},
            {"Rules": [{"Actions": switched_actions}]},
        ]
        changed_at = datetime.now(timezone.utc).isoformat()

        self.failover.lambda_handler(
            self.event(AlarmArn="eks-down", StateChangeTime=changed_at), None
        )

        self.elb.modify_rule.assert_called_once_with(RuleArn="rule", Actions=switched_actions)
        self.assertEqual(self.elb.describe_rules.call_count, 2)
        self.sns.publish.assert_called_once()
        self.assertEqual(self.sns.publish.call_args.kwargs["TopicArn"], "alerts")
        self.assertEqual(json.loads(self.sns.publish.call_args.kwargs["Message"]), {
            "type": "failover_succeeded",
            "AlarmArn": "eks-down",
            "StateChangeTime": changed_at,
        })

    def test_eks_down_does_not_publish_when_describe_rules_does_not_confirm_switch(self):
        self.elb.describe_rules.side_effect = [
            {"Rules": [{"Actions": self.actions}]},
            {"Rules": [{"Actions": deepcopy(self.actions)}]},
        ]

        with self.assertRaisesRegex(RuntimeError, "did not confirm"):
            self.failover.lambda_handler(self.event(AlarmArn="eks-down"), None)

        self.elb.modify_rule.assert_called_once()
        self.sns.publish.assert_not_called()

    def test_no_healthy_onprem_target_leaves_rule_unchanged(self):
        self.elb.describe_target_health.return_value = {
            "TargetHealthDescriptions": [{"TargetHealth": {"State": "unhealthy"}}]
        }

        with self.assertRaisesRegex(RuntimeError, "No healthy"):
            self.failover.lambda_handler(self.event(), None)

        self.elb.modify_rule.assert_not_called()

    def test_empty_onprem_target_group_leaves_rule_unchanged(self):
        self.elb.describe_target_health.return_value = {"TargetHealthDescriptions": []}

        with self.assertRaisesRegex(RuntimeError, "No healthy"):
            self.failover.lambda_handler(self.event(), None)

        self.elb.modify_rule.assert_not_called()

    def test_duplicate_alarm_does_not_modify_already_switched_rule(self):
        groups = self.actions[0]["ForwardConfig"]["TargetGroups"]
        groups[0]["Weight"] = 100
        groups[1]["Weight"] = 0

        self.failover.lambda_handler(self.event(AlarmArn="eks-down"), None)

        self.elb.modify_rule.assert_not_called()
        self.sns.publish.assert_not_called()

    def test_other_alarm_or_state_does_not_change_rule(self):
        for overrides in ({"AlarmArn": "other"}, {"NewStateValue": "INSUFFICIENT_DATA"}):
            with self.subTest(overrides=overrides):
                with self.assertRaises(ValueError):
                    self.failover.lambda_handler(self.event(**overrides), None)

        self.elb.describe_rules.assert_not_called()

    def test_other_topic_does_not_change_rule(self):
        event = self.event()
        event["Records"][0]["Sns"]["TopicArn"] = "other"

        with self.assertRaisesRegex(ValueError, "SNS topic"):
            self.failover.lambda_handler(event, None)

        self.elb.describe_rules.assert_not_called()

    def test_expired_alarm_does_not_change_rule(self):
        old = datetime.now(timezone.utc) - timedelta(minutes=6)

        with self.assertRaisesRegex(ValueError, "time window"):
            self.failover.lambda_handler(self.event(StateChangeTime=old.isoformat()), None)

        self.elb.describe_rules.assert_not_called()

    def test_unexpected_target_group_does_not_change_rule(self):
        self.actions[0]["ForwardConfig"]["TargetGroups"][0]["TargetGroupArn"] = "other"

        with self.assertRaisesRegex(ValueError, "unexpected target groups"):
            self.failover.lambda_handler(self.event(), None)

        self.elb.modify_rule.assert_not_called()

    def test_ok_keeps_traffic_on_onprem_for_manual_recovery(self):
        for group in self.actions[0]["ForwardConfig"]["TargetGroups"]:
            group["Weight"] = 100 if group["TargetGroupArn"] == "onprem" else 0

        for arn in ("alarm", "eks-down"):
            with self.subTest(arn=arn):
                with self.assertLogs(level="INFO") as logs:
                    self.failover.lambda_handler(self.event(AlarmArn=arn, NewStateValue="OK"), None)
                self.assertIn("manual recovery required", "\n".join(logs.output))

        self.elb.describe_rules.assert_not_called()
        self.elb.describe_target_health.assert_not_called()
        self.elb.modify_rule.assert_not_called()
        self.sns.publish.assert_not_called()


if __name__ == "__main__":
    unittest.main()
