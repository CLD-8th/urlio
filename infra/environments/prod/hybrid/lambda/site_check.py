import logging
import os
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

import boto3


logger = logging.getLogger()
logger.setLevel(logging.INFO)

elbv2 = boto3.client("elbv2")


def serving_target_groups():
    rule = elbv2.describe_rules(RuleArns=[os.environ["RULE_ARN"]])["Rules"][0]
    for action in rule["Actions"]:
        if action["Type"] == "forward":
            return [
                group["TargetGroupArn"]
                for group in action["ForwardConfig"]["TargetGroups"]
                if group.get("Weight", 1) > 0
            ]
    return []


def healthy_serving_targets():
    count = 0
    for arn in serving_target_groups():
        descriptions = elbv2.describe_target_health(TargetGroupArn=arn)[
            "TargetHealthDescriptions"
        ]
        count += sum(
            1 for item in descriptions if item["TargetHealth"]["State"] == "healthy"
        )
    return count


def lambda_handler(event, context):
    url = os.environ["SITE_URL"]
    timeout = float(os.environ.get("TIMEOUT_SECONDS", "5"))

    if healthy_serving_targets() == 0:
        logger.info("No healthy targets in serving target groups; skipping site check")
        return {"skipped": True}

    request = Request(url, headers={"User-Agent": "urlio-site-check"})
    try:
        with urlopen(request, timeout=timeout) as response:
            status = response.status
    except HTTPError as error:
        status = error.code
    except (URLError, TimeoutError, OSError) as error:
        raise RuntimeError(f"Site check failed: {url} unreachable ({error})") from error

    if not 200 <= status < 400:
        raise RuntimeError(f"Site check failed: {url} returned {status}")

    logger.info("Site check ok: %s %s", url, status)
    return {"status": status}
