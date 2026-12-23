output "rds_db_identifier" {
  value = module.rds.db_identifier
}

# eks 루트 · ConfigMap · 관리용 EC2 역할 정책이 읽는 계약
output "rds_endpoint" {
  description = "ConfigMap DB_URL 의 호스트"
  value       = module.rds.endpoint
}

output "rds_port" {
  value = module.rds.port
}

output "rds_db_name" {
  value = module.rds.db_name
}

output "rds_secret_arn" {
  description = "관리용 EC2 역할 인라인 정책의 Resource · Secret 생성에 씀"
  value       = module.rds.secret_arn
}

output "redis_endpoint" {
  description = "ConfigMap REDIS_HOST — Valkey 기본 엔드포인트 (이름은 Redis 프로토콜 호환 의미 · eks 루트 계약)"
  value       = module.cache.endpoint
}

output "redis_port" {
  value = module.cache.port
}

output "events_table" {
  description = "링크별 일일 클릭 통계 테이블 이름 — ConfigMap APP_EVENTS_TABLE"
  value       = aws_dynamodb_table.click_stats.name
}

output "events_table_arn" {
  value = aws_dynamodb_table.click_stats.arn
}
