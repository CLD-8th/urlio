data "aws_caller_identity" "current" {}

locals {
  account_id  = data.aws_caller_identity.current.account_id
  bucket_name = "${local.team_id}-tfstate-${var.bucket_date}"

  allowed_principals = concat(
    [
      "arn:aws:iam::${local.account_id}:user/${local.team_id}",
      "arn:aws:iam::${local.account_id}:role/${local.team_id}-*",
    ],
    [for u in var.admin_users : "arn:aws:iam::${local.account_id}:user/${u}"],
  )
}

data "aws_iam_policy_document" "state" {
  statement {
    sid     = "DenyOthers"
    effect  = "Deny"
    actions = ["s3:*"]
    resources = [
      aws_s3_bucket.state.arn,
      "${aws_s3_bucket.state.arn}/*",
    ]

    principals {
      type        = "*"
      identifiers = ["*"]
    }

    condition {
      test     = "ArnNotLike"
      variable = "aws:PrincipalArn"
      values   = local.allowed_principals
    }
  }

  statement {
    sid     = "DenyInsecureTransport"
    effect  = "Deny"
    actions = ["s3:*"]
    resources = [
      aws_s3_bucket.state.arn,
      "${aws_s3_bucket.state.arn}/*",
    ]

    principals {
      type        = "*"
      identifiers = ["*"]
    }

    condition {
      test     = "Bool"
      variable = "aws:SecureTransport"
      values   = ["false"]
    }
  }
}
