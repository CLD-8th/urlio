ephemeral "random_password" "expire_links_auth" {
  length  = 48
  special = false
}

resource "aws_secretsmanager_secret" "expire_links_auth" {
  name = "${local.team_id}/${var.environment}/urlio/expire-links-auth"
}

resource "aws_secretsmanager_secret_version" "expire_links_auth" {
  secret_id                = aws_secretsmanager_secret.expire_links_auth.id
  secret_string_wo         = jsonencode({ token = ephemeral.random_password.expire_links_auth.result })
  secret_string_wo_version = 1
}

# 두 클러스터(EKS·온프레미스)가 같은 JWT_SECRET 을 쓰도록 Secrets Manager 에 한 곳으로 둔다
ephemeral "random_password" "jwt" {
  length  = 64
  special = false
}

resource "aws_secretsmanager_secret" "jwt" {
  name = "${local.team_id}/${var.environment}/urlio/jwt"
}

resource "aws_secretsmanager_secret_version" "jwt" {
  secret_id                = aws_secretsmanager_secret.jwt.id
  secret_string_wo         = jsonencode({ JWT_SECRET = ephemeral.random_password.jwt.result })
  secret_string_wo_version = 1
}

ephemeral "random_password" "grafana_admin" {
  length  = 32
  special = false
}

resource "aws_secretsmanager_secret" "grafana_admin" {
  name = "${local.team_id}/${var.environment}/urlio/grafana-admin"
}

resource "aws_secretsmanager_secret_version" "grafana_admin" {
  secret_id                = aws_secretsmanager_secret.grafana_admin.id
  secret_string_wo         = jsonencode({ username = "admin", password = ephemeral.random_password.grafana_admin.result })
  secret_string_wo_version = 1
}

data "aws_iam_policy_document" "eso" {
  statement {
    sid       = "ReadRdsManagedSecret"
    effect    = "Allow"
    actions   = ["secretsmanager:GetSecretValue", "secretsmanager:DescribeSecret"]
    resources = [local.db.rds_secret_arn]
  }

  statement {
    sid       = "ReadExpireLinksAuthSecret"
    effect    = "Allow"
    actions   = ["secretsmanager:GetSecretValue", "secretsmanager:DescribeSecret"]
    resources = [aws_secretsmanager_secret.expire_links_auth.arn]
  }

  statement {
    sid       = "ReadJwtSecret"
    effect    = "Allow"
    actions   = ["secretsmanager:GetSecretValue", "secretsmanager:DescribeSecret"]
    resources = [aws_secretsmanager_secret.jwt.arn]
  }

  statement {
    sid       = "ReadGrafanaAdminSecret"
    effect    = "Allow"
    actions   = ["secretsmanager:GetSecretValue", "secretsmanager:DescribeSecret"]
    resources = [aws_secretsmanager_secret.grafana_admin.arn]
  }

  statement {
    sid     = "ReadSlackWebhookSecret"
    effect  = "Allow"
    actions = ["secretsmanager:GetSecretValue", "secretsmanager:DescribeSecret"]
    resources = [
      "arn:aws:secretsmanager:${var.region}:${local.account_id}:secret:${local.team_id}/${var.environment}/urlio/slack-webhook/alerts-??????",
      "arn:aws:secretsmanager:${var.region}:${local.account_id}:secret:${local.team_id}/${var.environment}/urlio/slack-webhook/deploy-??????",
    ]
  }
}

resource "aws_iam_role" "eso" {
  name                 = "${local.name_prefix}-eso-role"
  assume_role_policy   = data.aws_iam_policy_document.pod_identity_trust.json
  permissions_boundary = local.boundary_arn

  tags = { Name = "${local.name_prefix}-eso-role" }
}

resource "aws_iam_role_policy" "eso" {
  name   = "${local.name_prefix}-eso-read-secrets"
  role   = aws_iam_role.eso.id
  policy = data.aws_iam_policy_document.eso.json
}

resource "aws_eks_pod_identity_association" "eso" {
  cluster_name    = module.eks.cluster_name
  namespace       = "external-secrets"
  service_account = "external-secrets"
  role_arn        = aws_iam_role.eso.arn

  depends_on = [aws_iam_role_policy.eso]
}
