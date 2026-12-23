data "terraform_remote_state" "hybrid" {
  backend = "s3"

  config = {
    bucket = var.state_bucket
    key    = "${var.environment}/hybrid/terraform.tfstate"
    region = var.region
  }
}

data "terraform_remote_state" "data" {
  backend = "s3"

  config = {
    bucket = var.state_bucket
    key    = "${var.environment}/data/terraform.tfstate"
    region = var.region
  }
}

data "terraform_remote_state" "eks" {
  backend = "s3"

  config = {
    bucket = var.state_bucket
    key    = "${var.environment}/eks/terraform.tfstate"
    region = var.region
  }
}

data "terraform_remote_state" "edge" {
  backend = "s3"

  config = {
    bucket = var.state_bucket
    key    = "${var.environment}/edge/terraform.tfstate"
    region = var.region
  }
}

data "aws_caller_identity" "current" {}

data "aws_partition" "current" {}

data "aws_lb" "app" {
  name = "${local.name_prefix}-alb"
}

data "aws_lb_target_group" "eks" {
  name = "${local.name_prefix}-tg-eks"
}

data "aws_lb_target_group" "onprem" {
  name = "${local.name_prefix}-tg-onprem"
}

data "aws_elasticache_replication_group" "cache" {
  replication_group_id = "${local.name_prefix}-cache"
}

locals {
  team_id     = "team0${var.team_number}"
  team_tag    = "3${var.team_number}"
  name_prefix = "${local.team_id}-${var.environment}"

  alarm_arn_prefix                 = "arn:${data.aws_partition.current.partition}:cloudwatch:${var.region}:${data.aws_caller_identity.current.account_id}:alarm:"
  alb_5xx_alarm_arn                = "${local.alarm_arn_prefix}${data.terraform_remote_state.hybrid.outputs.alb_5xx_alarm_name}"
  eks_down_alarm_arn               = "${local.alarm_arn_prefix}${local.name_prefix}-eks-down"
  onprem_unhealthy_alarm_arn       = "${local.alarm_arn_prefix}${local.name_prefix}-onprem-unhealthy"
  failover_lambda_errors_alarm_arn = "${local.alarm_arn_prefix}${local.name_prefix}-failover-lambda-errors"
}
