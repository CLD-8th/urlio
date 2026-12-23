resource "aws_ecr_repository" "app" {
  name                 = "${local.team_id}/urlio"
  image_tag_mutability = "IMMUTABLE"

  # 기본 스캔(무료) — CI 의 trivy 이미지 검사와 함께 이중 확인
  image_scanning_configuration {
    scan_on_push = true
  }
}
