# 같은 환경의 network 루트 state 를 읽음 — outputs 만 보임
data "terraform_remote_state" "network" {
  backend = "s3"

  config = {
    bucket = var.state_bucket
    key    = "${var.environment}/network/terraform.tfstate"
    region = var.region
  }
}

locals {
  team_id  = "team0${var.team_number}"
  team_tag = "3${var.team_number}"

  name_prefix = "${local.team_id}-${var.environment}"
  net         = data.terraform_remote_state.network.outputs

  click_stats_table_name = "${local.name_prefix}-urlio-click-stats"
}

module "rds" {
  source = "../../../modules/rds-mysql"

  identifier         = "${local.name_prefix}-db"
  subnet_ids         = local.net.isolated_subnet_ids
  security_group_ids = [local.net.db_sg_id]
  instance_class     = var.db_instance_class
  multi_az           = var.db_multi_az
}

module "cache" {
  source = "../../../modules/elasticache-valkey"

  name               = "${local.name_prefix}-cache"
  subnet_ids         = local.net.isolated_subnet_ids
  security_group_ids = [local.net.cache_sg_id]
  node_type          = var.cache_node_type
  num_cache_clusters = var.cache_num_nodes
}
