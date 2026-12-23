resource "aws_route53_record" "cloudfront" {
  zone_id = data.aws_route53_zone.hosted_zone.zone_id
  name    = local.domain_name
  type    = "A"

  alias {
    name                   = module.cloudfront.cloudfront_distribution_domain_name
    zone_id                = module.cloudfront.cloudfront_distribution_hosted_zone_id
    evaluate_target_health = false
  }
}
