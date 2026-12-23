output "endpoint" {
  description = "Valkey 기본 엔드포인트의 호스트 이름 — ConfigMap의 REDIS_HOST 값"
  value       = aws_elasticache_replication_group.this.primary_endpoint_address
}

output "port" {
  value = aws_elasticache_replication_group.this.port
}
