locals {
  team_tag    = "3${var.team_number}"
  team_id     = "team0${var.team_number}"
  domain_name = "urlio.${trimsuffix(data.aws_route53_zone.hosted_zone.name, ".")}"
}

data "aws_route53_zone" "hosted_zone" {
  name = var.hosted_zone_domain_name
}

data "terraform_remote_state" "hybrid" {
  backend = "s3"

  config = {
    bucket = var.state_bucket
    key    = "prod/hybrid/terraform.tfstate"
    region = var.region
  }
}

module "acm" {
  source  = "terraform-aws-modules/acm/aws"
  version = "~> 6.0"
  providers = {
    aws = aws.global
  }

  domain_name = local.domain_name
  zone_id     = data.aws_route53_zone.hosted_zone.zone_id

  validation_method   = "DNS"
  wait_for_validation = true

  tags = {
    Name = "${local.team_id}-alb-acm"
  }
}

module "cloudfront" {
  source  = "terraform-aws-modules/cloudfront/aws"
  version = "~> 6.0"

  aliases = [local.domain_name]

  origin = {
    alb = {
      domain_name = trimsuffix(data.terraform_remote_state.hybrid.outputs.app_domain_name, ".")

      vpc_origin_config = {
        vpc_origin_id = data.terraform_remote_state.hybrid.outputs.cloudfront_vpc_origin_id
      }
    }
  }

  default_cache_behavior = {
    target_origin_id           = "alb"
    viewer_protocol_policy     = "redirect-to-https"
    allowed_methods            = ["GET", "HEAD", "OPTIONS", "PUT", "POST", "PATCH", "DELETE"]
    cache_policy_name          = "Managed-CachingDisabled"
    origin_request_policy_name = "Managed-AllViewer"
  }

  viewer_certificate = {
    acm_certificate_arn = module.acm.acm_certificate_arn
    ssl_support_method  = "sni-only"
  }
}
