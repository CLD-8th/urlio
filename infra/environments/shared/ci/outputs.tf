output "ecr_repository_url" {
  description = "이미지 주소의 접두사 — overlays/eks의 image 값"
  value       = aws_ecr_repository.app.repository_url
}

output "ecr_push_role_arn" {
  value = aws_iam_role.ecr_push.arn
}

output "terraform_plan_role_arn" {
  value = aws_iam_role.terraform_plan.arn
}
