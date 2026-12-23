output "hub_instance_id" {
  description = "Session Manager 대상"
  value       = aws_instance.hub.id
}

output "hub_private_ip" {
  description = "Node 에서 ping 으로 확인할 허브의 VPC 사설 주소"
  value       = aws_instance.hub.private_ip
}

output "wg_cidr" {
  value = var.wg_cidr
}

output "alb_dns_name" {
  value = aws_lb.app.dns_name
}

output "cloudfront_vpc_origin_id" {
  description = "CloudFront 배포에서 사용할 VPC origin ID"
  value       = aws_cloudfront_vpc_origin.app.id
}

output "app_domain_name" {
  description = "ALB를 가리키는 Route 53 레코드의 정규화된 도메인 이름"
  value       = aws_route53_record.app.fqdn
}

output "acm_certificate_arn" {
  description = "ALB ACM 인증서 ARN"
  value       = module.acm.acm_certificate_arn
}

output "alb_sg_id" {
  description = "TargetGroupBinding networking에 넣을 ALB 보안 그룹"
  value       = aws_security_group.alb.id
}

output "tg_eks_arn" {
  value = aws_lb_target_group.eks.arn
}

output "tg_onprem_arn" {
  value = aws_lb_target_group.onprem.arn
}

output "weighted_rule_arn" {
  description = "전환 Lambda가 가중치를 바꿀 리스너 규칙"
  value       = aws_lb_listener_rule.weighted.arn
}

output "alerts_topic_arn" {
  description = "CloudWatch 알람 알림 SNS 토픽 ARN"
  value       = aws_sns_topic.alerts.arn
}

output "alb_5xx_alarm_name" {
  description = "ALB 자체 5xx 알람 이름"
  value       = aws_cloudwatch_metric_alarm.alb_5xx.alarm_name
}

output "slack_lambda_name" {
  description = "CloudWatch 알람을 Slack으로 전달하는 Lambda 함수 이름"
  value       = module.slack_lambda.lambda_function_name
}
