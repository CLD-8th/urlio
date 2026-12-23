locals {
  team_id  = "team0${var.team_number}"
  team_tag = "3${var.team_number}"

  tags = {
    Team        = local.team_tag
    Project     = "urlio"
    Environment = var.environment
    Owner       = var.student_id
    ManagedBy   = "terraform"
  }
}
