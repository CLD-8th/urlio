output "instance_id" {
  description = "Session Manager로 접속할 관리용 EC2 인스턴스 ID — aws ssm start-session --target"
  value       = aws_instance.this.id
}

output "role_arn" {
  description = "EKS Access Entry에 지정할 principal_arn(IAM 역할 ARN)"
  value       = aws_iam_role.this.arn
}

output "role_name" {
  value = aws_iam_role.this.name
}
