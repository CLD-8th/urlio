output "cluster_name" {
  value = module.eks.cluster_name
}

output "expire_links_auth_secret_arn" {
  description = "Secrets Manager ARN for the FR-6 link-expiration token"
  value       = aws_secretsmanager_secret.expire_links_auth.arn
}

output "cluster_endpoint" {
  description = "프라이빗 엔드포인트 — VPC 안(관리용 EC2)에서만 닿음"
  value       = module.eks.cluster_endpoint
}

output "cluster_security_group_id" {
  description = "모듈이 만든 클러스터 SG (admin-sg -> 443 규칙)"
  value       = module.eks.cluster_security_group_id
}

output "node_group_name" {
  value = "${local.name_prefix}-ng"
}

output "node_security_group_id" {
  description = "노드 SG — db-sg · cache-sg 규칙의 소스"
  value       = module.eks.node_security_group_id
}

output "admin_instance_id" {
  description = "Session Manager 대상"
  value       = module.admin_ec2.instance_id
}

output "admin_role_arn" {
  value = module.admin_ec2.role_arn
}

output "pod_identity_roles" {
  description = "Pod Identity 역할 3종 — SA ↔ 역할"
  value = {
    "kube-system/aws-load-balancer-controller" = aws_iam_role.alb_controller.arn
    "kube-system/ebs-csi-controller-sa"        = aws_iam_role.ebs_csi.arn
    "default/urlio"                            = aws_iam_role.app.arn
  }
}

output "kubeconfig_command" {
  description = "관리용 EC2 에서 실행"
  value       = "aws eks update-kubeconfig --region ${var.region} --name ${module.eks.cluster_name}"
}

output "jwt_secret_arn" {
  description = "두 클러스터가 공유하는 JWT_SECRET 의 Secrets Manager ARN (EKS 는 ESO, 온프레미스는 kubectl 로 주입)"
  value       = aws_secretsmanager_secret.jwt.arn
}

output "grafana_admin_secret_arn" {
  description = "Grafana admin 계정의 Secrets Manager ARN"
  value       = aws_secretsmanager_secret.grafana_admin.arn
}
