import json
import os
from urllib.error import HTTPError, URLError
from urllib.parse import urlsplit
from urllib.request import Request, urlopen

import boto3


secrets = boto3.client("secretsmanager")
STATUS_COLORS = {"ALARM": "#D63232", "OK": "#21834A"}


def lambda_handler(event, context):
    for record in event["Records"]:
        sns = record["Sns"]
        if sns["TopicArn"] != os.environ["TOPIC_ARN"]:
            raise ValueError("Unexpected SNS topic")

        message = format_message(json.loads(sns["Message"]))
        webhook = secrets.get_secret_value(SecretId=os.environ["SECRET_ARN"])[
            "SecretString"
        ]
        send_to_slack(webhook, message)


def format_message(payload):
    if payload.get("type") == "failover_succeeded":
        title = "[FAILOVER SUCCESS] ALB traffic switched to on-premises"
        color = STATUS_COLORS["OK"]
        details = [
            "Verified weights: EKS 0% / on-premises 100%",
            f"Trigger time: {payload['StateChangeTime']}",
            f"Alarm ARN: {payload['AlarmArn']}",
        ]
    else:
        state = payload["NewStateValue"]
        title = f"[{state}] {payload['AlarmName']}"
        color = STATUS_COLORS.get(state, "#6B7280")
        details = [
            f"Reason: {payload['NewStateReason']}",
            f"Time: {payload['StateChangeTime']}",
            f"Alarm ARN: {payload['AlarmArn']}",
        ]

    return {
        "attachments": [
            {
                "color": color,
                "title": title,
                "text": "\n".join(details),
                "fallback": title,
            }
        ],
        "mrkdwn": False,
    }


def send_to_slack(webhook, message):
    parsed = urlsplit(webhook)
    if (
        any(character.isspace() for character in webhook)
        or parsed.scheme != "https"
        or parsed.netloc not in {"hooks.slack.com", "hooks.slack-gov.com"}
        or not parsed.path.startswith("/services/")
    ):
        raise ValueError("Slack webhook secret must be a plain-text Slack HTTPS URL")

    request = Request(
        webhook,
        data=json.dumps(message).encode("utf-8"),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    try:
        with urlopen(request, timeout=10) as response:
            if response.read() != b"ok":
                raise RuntimeError("Slack webhook returned an unexpected response")
    except (HTTPError, URLError, TimeoutError, OSError, ValueError):
        raise RuntimeError("Slack webhook delivery failed") from None
