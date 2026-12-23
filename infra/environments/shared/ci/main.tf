data "aws_caller_identity" "current" {}

data "aws_iam_openid_connect_provider" "github" {
  url = "https://token.actions.githubusercontent.com"
}

locals {
  team_id  = "team0${var.team_number}"
  team_tag = "3${var.team_number}"

  github_owner    = "<github_org>"
  github_owner_id = "320804158"

  github_app_repo      = "project3-team01-urlio-app"
  github_app_repo_id   = "1468313038"
  github_infra_repo    = "project3-team01-urlio-infra"
  github_infra_repo_id = "1468313225"

  account_id = data.aws_caller_identity.current.account_id
}
