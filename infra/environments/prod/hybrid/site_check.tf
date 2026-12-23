# 사용자와 같은 경로(CloudFront → ALB → 앱)로 사이트를 주기적으로 호출하는 외부 확인
# - CloudFront 지표 · 알람은 us-east-1 에만 있는데, 과정 정책상 us-east-1 CloudWatch 를 쓸 수 없어 서울 리전에서 대신 확인
# - 실패하면 Lambda 가 예외를 내고, 기본 지표 AWS/Lambda Errors 로 알람 → 기존 alerts 토픽 → Slack
# - 지금 트래픽을 받는 대상 그룹(가중치 > 0)에 healthy 대상이 없으면 확인을 건너뜀
#   → 리소스를 올리고 내리는 동안 · 밤에는 울리지 않고, 트래픽을 받는 쪽이 준비된 순간부터 확인
#   → 대상 전체 장애는 eks-down 알람이 담당하고, 이 확인은 "대상은 정상인데 사이트가 안 되는" 경우를 잡음

locals {
  site_check_url = "https://urlio.${trimsuffix(data.aws_route53_zone.hosted_zone.name, ".")}/"
}

data "aws_iam_policy_document" "site_check_lambda" {
  statement {
    actions   = ["elasticloadbalancing:DescribeRules", "elasticloadbalancing:DescribeTargetHealth"]
    resources = ["*"]
  }
}

module "site_check_lambda" {
  source  = "terraform-aws-modules/lambda/aws"
  version = "8.1.0"

  function_name = "${local.name_prefix}-site-check"
  description   = "Call the public site through CloudFront and fail when it does not respond"
  handler       = "site_check.lambda_handler"
  runtime       = "python3.13"
  timeout       = 15
  source_path   = "${path.module}/lambda/site_check.py"
  artifacts_dir = "${path.module}/.terraform/lambda-builds"

  role_permissions_boundary         = local.boundary_arn
  attach_policy_json                = true
  policy_json                       = data.aws_iam_policy_document.site_check_lambda.json
  cloudwatch_logs_retention_in_days = 14
  reserved_concurrent_executions    = 1

  # 실패를 재시도하면 Errors 가 부풀어 오르므로 재시도 없음
  create_async_event_config                 = true
  create_current_version_async_event_config = false
  maximum_retry_attempts                    = 0
  maximum_event_age_in_seconds              = 60

  environment_variables = {
    SITE_URL        = local.site_check_url
    TIMEOUT_SECONDS = "5"
    RULE_ARN        = aws_lb_listener_rule.weighted.arn
  }

  allowed_triggers = {
    schedule = {
      principal  = "events.amazonaws.com"
      source_arn = aws_cloudwatch_event_rule.site_check.arn
    }
  }
  create_current_version_allowed_triggers = false
}

resource "aws_cloudwatch_event_rule" "site_check" {
  name                = "${local.name_prefix}-site-check"
  description         = "Run the site check every minute"
  schedule_expression = "rate(1 minute)"
}

resource "aws_cloudwatch_event_target" "site_check" {
  rule = aws_cloudwatch_event_rule.site_check.name
  arn  = module.site_check_lambda.lambda_function_arn
}

resource "aws_cloudwatch_metric_alarm" "site_down" {
  alarm_name          = "${local.name_prefix}-site-down"
  alarm_description   = "Public site check failed 2 minutes in a row (CloudFront -> ALB -> app)"
  namespace           = "AWS/Lambda"
  metric_name         = "Errors"
  statistic           = "Sum"
  period              = 60
  evaluation_periods  = 2
  datapoints_to_alarm = 2
  threshold           = 1
  comparison_operator = "GreaterThanOrEqualToThreshold"
  treat_missing_data  = "notBreaching"
  alarm_actions       = [aws_sns_topic.alerts.arn]
  ok_actions          = [aws_sns_topic.alerts.arn]

  dimensions = {
    FunctionName = module.site_check_lambda.lambda_function_name
  }
}
