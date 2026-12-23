import importlib.util
import json
import os
import sys
import types
import unittest
from pathlib import Path
from unittest.mock import Mock, patch
from urllib.error import URLError


SOURCE = Path(__file__).parents[1] / "lambda" / "slack.py"
WEBHOOK = "https://hooks.slack.com/services/example/test/token"


class SlackTest(unittest.TestCase):
    def setUp(self):
        self.secrets = Mock()
        boto3 = types.ModuleType("boto3")
        boto3.client = Mock(return_value=self.secrets)
        spec = importlib.util.spec_from_file_location("slack", SOURCE)
        self.slack = importlib.util.module_from_spec(spec)
        with patch.dict(sys.modules, {"boto3": boto3}):
            spec.loader.exec_module(self.slack)

        self.env = patch.dict(os.environ, {"SECRET_ARN": "secret", "TOPIC_ARN": "topic"})
        self.env.start()
        self.addCleanup(self.env.stop)
        self.secrets.get_secret_value.return_value = {"SecretString": WEBHOOK}
        self.alarm = {
            "AlarmName": "failover",
            "NewStateValue": "ALARM",
            "NewStateReason": "Threshold crossed",
            "StateChangeTime": "2026-01-01T00:00:00Z",
            "AlarmArn": "alarm",
        }
        self.event = {
            "Records": [
                {"Sns": {"TopicArn": "topic", "Message": json.dumps(self.alarm)}}
            ]
        }

    def test_alarm_sends_red_attachment_with_state_and_reason(self):
        response = Mock()
        response.__enter__ = Mock(return_value=response)
        response.__exit__ = Mock(return_value=False)
        response.read.return_value = b"ok"

        with patch.object(self.slack, "urlopen", return_value=response) as urlopen:
            self.slack.lambda_handler(self.event, None)

        self.secrets.get_secret_value.assert_called_once_with(SecretId="secret")
        request = urlopen.call_args.args[0]
        payload = json.loads(request.data)
        attachment, = payload["attachments"]
        self.assertEqual(attachment["color"], "#D63232")
        self.assertEqual(attachment["title"], "[ALARM] failover")
        self.assertEqual(attachment["fallback"], "[ALARM] failover")
        self.assertIn("Reason: Threshold crossed", attachment["text"])
        self.assertFalse(payload["mrkdwn"])

    def test_secret_is_read_again_after_rotation(self):
        with patch.object(self.slack, "send_to_slack") as send:
            self.slack.lambda_handler(self.event, None)
            self.secrets.get_secret_value.return_value = {
                "SecretString": "https://hooks.slack.com/services/rotated/test/token"
            }
            self.slack.lambda_handler(self.event, None)

        self.assertEqual(
            send.call_args.args[0], "https://hooks.slack.com/services/rotated/test/token"
        )

    def test_ok_is_green_and_insufficient_data_is_neutral(self):
        for state, color in (("OK", "#21834A"), ("INSUFFICIENT_DATA", "#6B7280")):
            with self.subTest(state=state):
                self.alarm["NewStateValue"] = state
                self.event["Records"][0]["Sns"]["Message"] = json.dumps(self.alarm)

                with patch.object(self.slack, "send_to_slack") as send:
                    self.slack.lambda_handler(self.event, None)

                attachment, = send.call_args.args[1]["attachments"]
                self.assertEqual(attachment["color"], color)
                self.assertEqual(attachment["title"], f"[{state}] failover")

    def test_verified_failover_is_forwarded_as_a_separate_success_message(self):
        self.event["Records"][0]["Sns"]["Message"] = json.dumps({
            "type": "failover_succeeded",
            "StateChangeTime": "2026-01-01T00:00:00Z",
            "AlarmArn": "eks-down",
        })

        with patch.object(self.slack, "send_to_slack") as send:
            self.slack.lambda_handler(self.event, None)

        send.assert_called_once()
        self.assertEqual(send.call_args.args[0], WEBHOOK)
        attachment, = send.call_args.args[1]["attachments"]
        self.assertEqual(attachment["color"], "#21834A")
        self.assertEqual(
            attachment["title"], "[FAILOVER SUCCESS] ALB traffic switched to on-premises"
        )
        self.assertEqual(
            attachment["text"],
            "Verified weights: EKS 0% / on-premises 100%\n"
            "Trigger time: 2026-01-01T00:00:00Z\n"
            "Alarm ARN: eks-down",
        )

    def test_secret_read_failure_propagates_without_posting(self):
        self.secrets.get_secret_value.side_effect = RuntimeError("access denied")

        with patch.object(self.slack, "send_to_slack") as send:
            with self.assertRaisesRegex(RuntimeError, "access denied"):
                self.slack.lambda_handler(self.event, None)

        send.assert_not_called()

    def test_other_topic_is_rejected_before_reading_secret(self):
        self.event["Records"][0]["Sns"]["TopicArn"] = "other"

        with self.assertRaisesRegex(ValueError, "SNS topic"):
            self.slack.lambda_handler(self.event, None)

        self.secrets.get_secret_value.assert_not_called()

    def test_invalid_secret_is_rejected_without_posting(self):
        for secret in (
            '{"url":"value"}',
            WEBHOOK + "\n",
            "https://example.com/services/token",
        ):
            with self.subTest(secret=secret), patch.object(self.slack, "urlopen") as urlopen:
                with self.assertRaises(ValueError):
                    self.slack.send_to_slack(secret, {"text": "message"})
                urlopen.assert_not_called()

    def test_delivery_failure_propagates_without_webhook_in_error(self):
        with patch.object(self.slack, "urlopen", side_effect=URLError(WEBHOOK)):
            with self.assertRaises(RuntimeError) as error:
                self.slack.send_to_slack(WEBHOOK, {"text": "message"})

        self.assertNotIn(WEBHOOK, str(error.exception))
        self.assertIsNone(error.exception.__cause__)

    def test_non_ok_response_is_a_failure(self):
        response = Mock()
        response.__enter__ = Mock(return_value=response)
        response.__exit__ = Mock(return_value=False)
        response.read.return_value = b"not ok"
        with patch.object(self.slack, "urlopen", return_value=response):
            with self.assertRaisesRegex(RuntimeError, "unexpected response"):
                self.slack.send_to_slack(WEBHOOK, {"text": "message"})


if __name__ == "__main__":
    unittest.main()
