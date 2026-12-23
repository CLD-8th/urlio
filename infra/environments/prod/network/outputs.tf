# 다음 루트(data · eks)가 terraform_remote_state 로 읽는 계약 — 이름을 바꾸면 읽는 쪽도 바꿔야 함
output "vpc_id" {
  value = module.network.vpc_id
}

output "vpc_cidr" {
  value = module.network.vpc_cidr
}

output "azs" {
  value = module.network.azs
}

output "public_subnet_ids" {
  value = module.network.public_subnet_ids
}

output "private_subnet_ids" {
  value = module.network.private_subnet_ids
}

output "isolated_subnet_ids" {
  value = module.network.isolated_subnet_ids
}

output "private_route_table_ids" {
  value = module.network.private_route_table_ids
}

output "nat_enabled" {
  value = module.network.nat_enabled
}

output "admin_sg_id" {
  value = module.security.admin_sg_id
}

output "db_sg_id" {
  value = module.security.db_sg_id
}

output "cache_sg_id" {
  value = module.security.cache_sg_id
}
