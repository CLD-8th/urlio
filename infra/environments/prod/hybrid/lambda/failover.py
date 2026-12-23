import json
import logging
import os
from datetime import datetime, timedelta, timezone

import boto3


logger = logging.getLogger()
logger.setLevel(logging.INFO)
elb = boto3.client("elbv2")
sns_client = boto3.client("sns")
MAX_EVENT_AGE = timedelta(minutes=5)


def lambda_handler(event, context):
    allowed_alarms = set(os.environ["ALARM_ARNS"].split(","))
    for record in event["Records"]:
        sns = record["Sns"]
        alarm = json.loads(sns["Message"])
        if sns["TopicArn"] != os.environ["TOPIC_ARN"]:
            raise ValueError("Unexpected SNS topic")

        if alarm["AlarmArn"] not in allowed_alarms:
            raise ValueError("Unexpected CloudWatch alarm")

        state = alarm["NewStateValue"]
        if state not in ("ALARM", "OK"):
            raise ValueError("Unexpected alarm state")

        changed_at = datetime.fromisoformat(alarm["StateChangeTime"])
        age = datetime.now(timezone.utc) - changed_at
        if age < timedelta(0) or age > MAX_EVENT_AGE:
            raise ValueError("Alarm event is outside the permitted time window")

        if state == "ALARM":
            changed = switch_traffic(to_onprem=True)
            if changed and alarm["AlarmArn"] == os.environ["EKS_DOWN_ALARM_ARN"]:
                _, groups = describe_weighted_rule(
                    os.environ["RULE_ARN"], os.environ["EKS_TG_ARN"], os.environ["ONPREM_TG_ARN"]
                )
                if {group["TargetGroupArn"]: group["Weight"] for group in groups} != {
                    os.environ["EKS_TG_ARN"]: 0,
                    os.environ["ONPREM_TG_ARN"]: 100,
                }:
                    raise RuntimeError("Listener rule did not confirm on-premises failover")

                sns_client.publish(
                    TopicArn=os.environ["ALERTS_TOPIC_ARN"],
                    Message=json.dumps({
                        "type": "failover_succeeded",
                        "AlarmArn": alarm["AlarmArn"],
                        "StateChangeTime": alarm["StateChangeTime"],
                    }),
                )
        else:
            # ADR-14: 복귀는 수동(런북). OK 에서는 가중치를 바꾸지 않고 기록만 남긴다 (Slack 은 alerts 토픽이 전달)
            logger.info(
                "Alarm %s is OK; traffic weights unchanged, manual recovery required (runbook)",
                alarm.get("AlarmName", alarm["AlarmArn"]),
            )


def switch_traffic(to_onprem):
    rule_arn = os.environ["RULE_ARN"]
    eks_arn = os.environ["EKS_TG_ARN"]
    onprem_arn = os.environ["ONPREM_TG_ARN"]
    target_arn = onprem_arn if to_onprem else eks_arn
    actions, groups = describe_weighted_rule(rule_arn, eks_arn, onprem_arn)

    if all(
        group["Weight"] == (100 if group["TargetGroupArn"] == target_arn else 0)
        for group in groups
    ):
        logger.info("Traffic already on %s", "on-premises" if to_onprem else "EKS")
        return False

    health = elb.describe_target_health(TargetGroupArn=target_arn)
    if not any(
        target["TargetHealth"]["State"] == "healthy"
        for target in health["TargetHealthDescriptions"]
    ):
        if to_onprem:
            raise RuntimeError("No healthy on-premises target; refusing to switch")
        raise RuntimeError("No healthy EKS target; refusing to switch back")

    for group in groups:
        group["Weight"] = 100 if group["TargetGroupArn"] == target_arn else 0

    elb.modify_rule(RuleArn=rule_arn, Actions=actions)
    logger.info("Updated ALB rule weights for %s", "on-premises" if to_onprem else "EKS")
    return True


def describe_weighted_rule(rule_arn, eks_arn, onprem_arn):
    actions = elb.describe_rules(RuleArns=[rule_arn])["Rules"][0]["Actions"]
    forwards = [action for action in actions if action["Type"] == "forward"]
    if len(forwards) != 1 or "ForwardConfig" not in forwards[0]:
        raise ValueError("Listener rule must have one weighted forward action")

    groups = forwards[0]["ForwardConfig"]["TargetGroups"]
    if len(groups) != 2 or {group["TargetGroupArn"] for group in groups} != {
        eks_arn,
        onprem_arn,
    }:
        raise ValueError("Listener rule has unexpected target groups")

    return actions, groups
