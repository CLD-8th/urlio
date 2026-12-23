resource "aws_secretsmanager_secret" "slack_webhook_alerts" {
  name = "${local.team_id}/${var.environment}/urlio/slack-webhook/alerts"
}

resource "aws_secretsmanager_secret" "slack_webhook_deploy" {
  name = "${local.team_id}/${var.environment}/urlio/slack-webhook/deploy"
}

resource "aws_sns_topic" "alerts" {
  name = "${local.name_prefix}-cloudwatch-alerts"
}

data "aws_iam_policy_document" "alerts_topic" {
  statement {
    sid       = "CloudWatchAlarms"
    effect    = "Allow"
    actions   = ["sns:Publish"]
    resources = [aws_sns_topic.alerts.arn]

    principals {
      type        = "Service"
      identifiers = ["cloudwatch.amazonaws.com"]
    }

    condition {
      test     = "ArnLike"
      variable = "aws:SourceArn"
      values   = ["arn:aws:cloudwatch:${var.region}:${local.account_id}:alarm:*"]
    }

    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [local.account_id]
    }
  }
}

resource "aws_sns_topic_policy" "alerts" {
  arn    = aws_sns_topic.alerts.arn
  policy = data.aws_iam_policy_document.alerts_topic.json
}

resource "aws_cloudwatch_metric_alarm" "alb_5xx" {
  alarm_name          = "${local.name_prefix}-alb-5xx"
  alarm_description   = "ALB-originated HTTP 5xx responses: at least 5 in one minute"
  namespace           = "AWS/ApplicationELB"
  metric_name         = "HTTPCode_ELB_5XX_Count"
  statistic           = "Sum"
  period              = 60
  evaluation_periods  = 1
  threshold           = 5
  comparison_operator = "GreaterThanOrEqualToThreshold"
  treat_missing_data  = "notBreaching"
  alarm_actions       = [aws_sns_topic.alerts.arn]
  ok_actions          = [aws_sns_topic.alerts.arn]

  dimensions = {
    LoadBalancer = aws_lb.app.arn_suffix
  }
}

data "aws_iam_policy_document" "slack_lambda" {
  statement {
    actions   = ["secretsmanager:GetSecretValue"]
    resources = [aws_secretsmanager_secret.slack_webhook_alerts.arn]
  }
}

module "slack_lambda" {
  source  = "terraform-aws-modules/lambda/aws"
  version = "8.1.0"

  function_name = "${local.name_prefix}-cloudwatch-to-slack"
  description   = "Forward CloudWatch alarms and verified failover notifications to Slack"
  handler       = "slack.lambda_handler"
  runtime       = "python3.13"
  timeout       = 30
  source_path   = "${path.module}/lambda/slack.py"
  artifacts_dir = "${path.module}/.terraform/lambda-builds"

  role_permissions_boundary         = local.boundary_arn
  attach_policy_json                = true
  policy_json                       = data.aws_iam_policy_document.slack_lambda.json
  cloudwatch_logs_retention_in_days = 14

  environment_variables = {
    SECRET_ARN = aws_secretsmanager_secret.slack_webhook_alerts.arn
    TOPIC_ARN  = aws_sns_topic.alerts.arn
  }

  allowed_triggers = {
    sns = {
      principal  = "sns.amazonaws.com"
      source_arn = aws_sns_topic.alerts.arn
    }
  }
  create_current_version_allowed_triggers = false
}

resource "aws_sns_topic_subscription" "slack_lambda" {
  topic_arn = aws_sns_topic.alerts.arn
  protocol  = "lambda"
  endpoint  = module.slack_lambda.lambda_function_arn

  depends_on = [aws_sns_topic_policy.alerts, module.slack_lambda]
}

resource "aws_cloudwatch_metric_alarm" "target_5xx" {
  alarm_name          = "${local.name_prefix}-target-5xx"
  alarm_description   = "Target-originated HTTP 5xx responses: at least 5 in one minute"
  namespace           = "AWS/ApplicationELB"
  metric_name         = "HTTPCode_Target_5XX_Count"
  statistic           = "Sum"
  period              = 60
  evaluation_periods  = 1
  threshold           = 5
  comparison_operator = "GreaterThanOrEqualToThreshold"
  treat_missing_data  = "notBreaching"
  alarm_actions       = [aws_sns_topic.alerts.arn]
  ok_actions          = [aws_sns_topic.alerts.arn]

  dimensions = {
    LoadBalancer = aws_lb.app.arn_suffix
  }
}

resource "aws_cloudwatch_metric_alarm" "onprem_unhealthy" {
  alarm_name          = "${local.name_prefix}-onprem-unhealthy"
  alarm_description   = "No healthy on-premises ALB targets for two minutes"
  namespace           = "AWS/ApplicationELB"
  metric_name         = "HealthyHostCount"
  statistic           = "Maximum"
  period              = 60
  evaluation_periods  = 2
  datapoints_to_alarm = 2
  threshold           = 1
  comparison_operator = "LessThanThreshold"
  treat_missing_data  = "missing"
  alarm_actions       = [aws_sns_topic.alerts.arn]
  ok_actions          = [aws_sns_topic.alerts.arn]

  dimensions = {
    LoadBalancer = aws_lb.app.arn_suffix
    TargetGroup  = aws_lb_target_group.onprem.arn_suffix
  }
}

resource "aws_cloudwatch_metric_alarm" "failover_lambda_errors" {
  alarm_name          = "${local.name_prefix}-failover-lambda-errors"
  alarm_description   = "At least one failover Lambda invocation error in one minute"
  namespace           = "AWS/Lambda"
  metric_name         = "Errors"
  statistic           = "Sum"
  period              = 60
  evaluation_periods  = 1
  datapoints_to_alarm = 1
  threshold           = 1
  comparison_operator = "GreaterThanOrEqualToThreshold"
  treat_missing_data  = "notBreaching"
  alarm_actions       = [aws_sns_topic.alerts.arn]

  dimensions = {
    FunctionName = module.failover_lambda.lambda_function_name
  }
}
