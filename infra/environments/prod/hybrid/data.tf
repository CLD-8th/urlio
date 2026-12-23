data "aws_caller_identity" "current" {}

# network 루트의 outputs 조회
data "terraform_remote_state" "network" {
  backend = "s3"

  config = {
    bucket = var.state_bucket
    key    = "prod/network/terraform.tfstate"
    region = var.region
  }
}

locals {
  team_id  = "team0${var.team_number}"
  team_tag = "3${var.team_number}"

  account_id   = data.aws_caller_identity.current.account_id
  name_prefix  = "${local.team_id}-${var.environment}"
  boundary_arn = "arn:aws:iam::${local.account_id}:policy/<permissions_boundary>"

  net = data.terraform_remote_state.network.outputs
}

# Ubuntu LTS 의 최신 AMI ID
data "aws_ssm_parameter" "hub_ami" {
  name = var.hub_ami_ssm_parameter
}
