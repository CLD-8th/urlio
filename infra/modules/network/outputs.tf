output "vpc_id" {
  value = aws_vpc.this.id
}

output "vpc_cidr" {
  value = aws_vpc.this.cidr_block
}

output "azs" {
  value = var.azs
}

output "public_subnet_ids" {
  description = "가용 영역(AZ) 순서(a · c)에 따라 로드 밸런서가 배치될 서브넷 ID 목록"
  value       = [for az in var.azs : aws_subnet.this["public-${substr(az, -1, 1)}"].id]
}

output "private_subnet_ids" {
  description = "가용 영역 순서에 따른 노드 및 관리용 EC2의 서브넷 ID 목록"
  value       = [for az in var.azs : aws_subnet.this["private-${substr(az, -1, 1)}"].id]
}

output "isolated_subnet_ids" {
  description = "가용 영역 순서에 따른 RDS 및 ElastiCache 서브넷 ID 목록"
  value       = [for az in var.azs : aws_subnet.this["isolated-${substr(az, -1, 1)}"].id]
}

output "private_route_table_ids" {
  description = "게이트웨이 엔드포인트에 연결할 경로가 추가되는 라우팅 테이블"
  value       = [for az in var.azs : aws_route_table.private[substr(az, -1, 1)].id]
}

output "nat_enabled" {
  value = var.enable_nat
}
