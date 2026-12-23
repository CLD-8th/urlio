data "aws_route53_zone" "hosted_zone" {
  name = var.hosted_zone_domain_name
}

locals {
  app_domain_name = "app.urlio.${data.aws_route53_zone.hosted_zone.name}"
}

module "acm" {
  source  = "terraform-aws-modules/acm/aws"
  version = "~> 6.0"

  domain_name = local.app_domain_name
  zone_id     = data.aws_route53_zone.hosted_zone.zone_id

  validation_method   = "DNS"
  wait_for_validation = true

  tags = {
    Name = "${local.team_id}-alb-acm"
  }
}

resource "aws_route53_record" "app" {
  zone_id = data.aws_route53_zone.hosted_zone.zone_id
  name    = local.app_domain_name
  type    = "A"

  alias {
    name                   = aws_lb.app.dns_name
    zone_id                = aws_lb.app.zone_id
    evaluate_target_health = false
  }
}
