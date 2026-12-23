resource "aws_elasticache_subnet_group" "this" {
  name       = "${var.name}-subnets"
  subnet_ids = var.subnet_ids
  tags       = { Name = "${var.name}-subnets" }
}

resource "aws_elasticache_replication_group" "this" {
  replication_group_id = var.name
  description          = "Urlio cache (Valkey)"

  engine         = "valkey"
  engine_version = var.engine_version
  node_type      = var.node_type
  port           = 6379

  num_cache_clusters         = var.num_cache_clusters
  automatic_failover_enabled = var.num_cache_clusters > 1
  multi_az_enabled           = var.num_cache_clusters > 1

  subnet_group_name  = aws_elasticache_subnet_group.this.name
  security_group_ids = var.security_group_ids

  # 콘솔 값과 같게 — 둘 다 끔 (전송 암호화를 켜면 앱이 TLS 로 붙어야 함)
  at_rest_encryption_enabled = true
  transit_encryption_enabled = false

  apply_immediately = true

  tags = { Name = var.name }
}
