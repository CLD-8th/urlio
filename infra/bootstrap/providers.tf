provider "aws" {
  region = var.region

  default_tags {
    tags = {
      Team        = local.team_tag
      Environment = var.environment
      Project     = "urlio"
      Owner       = var.student_id
      ManagedBy   = "terraform"
    }
  }
}
