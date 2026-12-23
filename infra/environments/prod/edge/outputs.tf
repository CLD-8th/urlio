output "cloudfront_distribution_domain_name" {
  description = "CloudFront 배포 도메인 이름"
  value       = module.cloudfront.cloudfront_distribution_domain_name
}

output "cloudfront_distribution_id" {
  description = "CloudFront 배포 ID"
  value       = module.cloudfront.cloudfront_distribution_id
}

output "cloudfront_route53_record_fqdn" {
  description = "CloudFront 배포를 가리키는 Route 53 레코드의 정규화된 도메인 이름(FQDN)"
  value       = aws_route53_record.cloudfront.fqdn
}
