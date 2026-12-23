resource "aws_sns_topic" "failover" {
  name = "${local.name_prefix}-alb-failover"
}

data "aws_iam_policy_document" "failover_topic" {
  statement {
    sid       = "CloudWatchAlarm"
    effect    = "Allow"
    actions   = ["sns:Publish"]
    resources = [aws_sns_topic.failover.arn]

    principals {
      type        = "Service"
      identifiers = ["cloudwatch.amazonaws.com"]
    }

    condition {
      test     = "ArnEquals"
      variable = "aws:SourceArn"
      values   = [aws_cloudwatch_metric_alarm.failover_test.arn, aws_cloudwatch_metric_alarm.eks_down.arn]
    }

    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [local.account_id]
    }
  }
}

resource "aws_sns_topic_policy" "failover" {
  arn    = aws_sns_topic.failover.arn
  policy = data.aws_iam_policy_document.failover_topic.json
}

# 이 지표는 발행하지 않는다. 수동으로 ALARM 상태를 지정해 연결을 시험한다.
resource "aws_cloudwatch_metric_alarm" "failover_test" {
  alarm_name          = "${local.name_prefix}-alb-failover-test"
  alarm_description   = "Manual test only: ALARM switches to on-premises, OK only notifies (manual recovery)"
  namespace           = "Urlio/FailoverTest"
  metric_name         = "ManualTrigger"
  statistic           = "Sum"
  period              = 60
  evaluation_periods  = 1
  threshold           = 1
  comparison_operator = "GreaterThanOrEqualToThreshold"
  treat_missing_data  = "missing"
  alarm_actions       = [aws_sns_topic.failover.arn, aws_sns_topic.alerts.arn]
  ok_actions          = [aws_sns_topic.failover.arn, aws_sns_topic.alerts.arn]
}

# ADR-14: EKS 에 healthy 대상이 2분 연속 없으면 온프레미스로 전환. 복귀는 런북으로 수동
# 파드가 모두 사라지면 대상이 등록 해제되어 HealthyHostCount 가 아예 발행되지 않음 → FILL(m1, 0) 으로 값 없음을 0 으로 봄
resource "aws_cloudwatch_metric_alarm" "eks_down" {
  alarm_name          = "${local.name_prefix}-eks-down"
  alarm_description   = "No healthy EKS target for 2 minutes: ALARM switches to on-premises, OK only notifies (manual recovery)"
  comparison_operator = "LessThanThreshold"
  threshold           = 1
  evaluation_periods  = 2
  datapoints_to_alarm = 2
  treat_missing_data  = "breaching"

  metric_query {
    id          = "healthy"
    expression  = "FILL(m1, 0)"
    label       = "HealthyHostCount (missing = 0)"
    return_data = true
  }

  metric_query {
    id = "m1"

    metric {
      namespace   = "AWS/ApplicationELB"
      metric_name = "HealthyHostCount"
      period      = 60
      stat        = "Minimum"
      dimensions = {
        LoadBalancer = aws_lb.app.arn_suffix
        TargetGroup  = aws_lb_target_group.eks.arn_suffix
      }
    }
  }

  alarm_actions = [aws_sns_topic.failover.arn, aws_sns_topic.alerts.arn]
  ok_actions    = [aws_sns_topic.failover.arn, aws_sns_topic.alerts.arn]
}

data "aws_iam_policy_document" "failover_lambda" {
  statement {
    actions   = ["elasticloadbalancing:DescribeRules", "elasticloadbalancing:DescribeTargetHealth"]
    resources = ["*"]
  }

  statement {
    actions   = ["elasticloadbalancing:ModifyRule"]
    resources = [aws_lb_listener_rule.weighted.arn]
  }

  statement {
    actions   = ["sns:Publish"]
    resources = [aws_sns_topic.alerts.arn]
  }
}

module "failover_lambda" {
  source  = "terraform-aws-modules/lambda/aws"
  version = "8.1.0"

  function_name = "${local.name_prefix}-alb-failover"
  description   = "Switch ALB traffic to on-premises on the failover alarms (recovery is manual)"
  handler       = "failover.lambda_handler"
  runtime       = "python3.13"
  timeout       = 30
  source_path   = "${path.module}/lambda/failover.py"
  artifacts_dir = "${path.module}/.terraform/lambda-builds"

  role_permissions_boundary                 = local.boundary_arn
  attach_policy_json                        = true
  policy_json                               = data.aws_iam_policy_document.failover_lambda.json
  cloudwatch_logs_retention_in_days         = 14
  reserved_concurrent_executions            = 1
  create_async_event_config                 = true
  create_current_version_async_event_config = false
  maximum_event_age_in_seconds              = 300

  environment_variables = {
    ALARM_ARNS         = join(",", [aws_cloudwatch_metric_alarm.failover_test.arn, aws_cloudwatch_metric_alarm.eks_down.arn])
    EKS_DOWN_ALARM_ARN = aws_cloudwatch_metric_alarm.eks_down.arn
    ALERTS_TOPIC_ARN   = aws_sns_topic.alerts.arn
    TOPIC_ARN          = aws_sns_topic.failover.arn
    RULE_ARN           = aws_lb_listener_rule.weighted.arn
    EKS_TG_ARN         = aws_lb_target_group.eks.arn
    ONPREM_TG_ARN      = aws_lb_target_group.onprem.arn
  }

  allowed_triggers = {
    sns = {
      principal  = "sns.amazonaws.com"
      source_arn = aws_sns_topic.failover.arn
    }
  }
  create_current_version_allowed_triggers = false
}

resource "aws_sns_topic_subscription" "failover_lambda" {
  topic_arn = aws_sns_topic.failover.arn
  protocol  = "lambda"
  endpoint  = module.failover_lambda.lambda_function_arn

  depends_on = [aws_sns_topic_policy.failover, module.failover_lambda]
}
