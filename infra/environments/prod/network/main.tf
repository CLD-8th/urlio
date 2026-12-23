data "aws_availability_zones" "available" {
  state = "available"
}

locals {
  team_id  = "team0${var.team_number}"
  team_tag = "3${var.team_number}"

  name_prefix  = "${local.team_id}-${var.environment}"
  cluster_name = "${local.team_id}-${var.environment}-eks"

  # 리전의 가용 영역 중 앞 두 개 — 서울은 2a · 2c 를 씀 (2b 는 대부분 인스턴스 유형이 없음)
  azs = [for az in data.aws_availability_zones.available.names : az if endswith(az, "a") || endswith(az, "c")]
}

module "network" {
  source = "../../../modules/network"

  name_prefix  = local.name_prefix
  vpc_cidr     = var.vpc_cidr
  azs          = local.azs
  enable_nat   = var.enable_nat
  single_nat   = var.single_nat
  cluster_name = local.cluster_name
}

resource "aws_vpc_endpoint" "dynamodb" {
  vpc_id            = module.network.vpc_id
  service_name      = "com.amazonaws.${var.region}.dynamodb"
  vpc_endpoint_type = "Gateway"
  route_table_ids   = module.network.private_route_table_ids

  tags = { Name = "${local.name_prefix}-dynamodb" }
}

module "security" {
  source = "../../../modules/security"

  name_prefix = local.name_prefix
  vpc_id      = module.network.vpc_id
}
