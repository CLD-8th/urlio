output "state_bucket" {
  description = "원격 Terraform 상태 버킷 이름 — 다른 루트의 backend.tf에 지정합니다."
  value       = aws_s3_bucket.state.id
}

output "state_bucket_arn" {
  value = aws_s3_bucket.state.arn
}
