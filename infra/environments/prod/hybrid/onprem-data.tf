# 온프레미스(터널 대역) → RDS·ElastiCache
# DB·캐시가 있는 isolated 서브넷의 Route Table — 응답이 허브를 거쳐 터널로 돌아가게
data "aws_route_table" "isolated" {
  subnet_id = local.net.isolated_subnet_ids[0]
}

resource "aws_route" "isolated_to_onprem" {
  route_table_id         = data.aws_route_table.isolated.id
  destination_cidr_block = var.wg_cidr
  network_interface_id   = aws_instance.hub.primary_network_interface_id
}

resource "aws_vpc_security_group_ingress_rule" "db_from_onprem" {
  security_group_id = local.net.db_sg_id
  cidr_ipv4         = var.wg_cidr
  ip_protocol       = "tcp"
  from_port         = 3306
  to_port           = 3306

  tags = { Name = "${local.name_prefix}-db-from-onprem", Owner = "<owner_id>" }
}

resource "aws_vpc_security_group_ingress_rule" "cache_from_onprem" {
  security_group_id = local.net.cache_sg_id
  cidr_ipv4         = var.wg_cidr
  ip_protocol       = "tcp"
  from_port         = 6379
  to_port           = 6379

  tags = { Name = "${local.name_prefix}-cache-from-onprem", Owner = "<owner_id>" }
}

# ALB(internal) 는 private 서브넷에 있음 — ALB → 온프레미스 NodePort 요청이 허브를 거쳐 터널로 가게
resource "aws_route" "private_to_onprem" {
  for_each               = toset(local.net.private_route_table_ids)
  route_table_id         = each.value
  destination_cidr_block = var.wg_cidr
  network_interface_id   = aws_instance.hub.primary_network_interface_id
}
