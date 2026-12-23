resource "aws_iam_role" "ecr_push" {
  name                 = "${local.team_id}-shared-gha-ecr-push"
  permissions_boundary = "arn:aws:iam::${local.account_id}:policy/<permissions_boundary>"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Federated = data.aws_iam_openid_connect_provider.github.arn }
      Action    = "sts:AssumeRoleWithWebIdentity"
      Condition = {
        StringEquals = {
          "token.actions.githubusercontent.com:aud" = "sts.amazonaws.com"
          "token.actions.githubusercontent.com:sub" = "repo:${local.github_owner}@${local.github_owner_id}/${local.github_app_repo}@${local.github_app_repo_id}:ref:refs/heads/main"
        }
      }
    }]
  })
}

resource "aws_iam_role_policy" "ecr_push" {
  name = "${local.team_id}-shared-ecr-push"
  role = aws_iam_role.ecr_push.id

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect   = "Allow"
        Action   = "ecr:GetAuthorizationToken"
        Resource = "*"
      },
      {
        Effect = "Allow"
        Action = [
          "ecr:BatchCheckLayerAvailability",
          "ecr:InitiateLayerUpload",
          "ecr:UploadLayerPart",
          "ecr:CompleteLayerUpload",
          "ecr:PutImage",
          "ecr:BatchGetImage",
          "ecr:DescribeImages",
          "ecr:GetDownloadUrlForLayer"
        ]
        Resource = aws_ecr_repository.app.arn
      }
    ]
  })
}

resource "aws_iam_role" "terraform_plan" {
  name                 = "${local.team_id}-shared-gha-terraform-plan"
  permissions_boundary = "arn:aws:iam::${local.account_id}:policy/<permissions_boundary>"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Federated = data.aws_iam_openid_connect_provider.github.arn }
      Action    = "sts:AssumeRoleWithWebIdentity"
      Condition = {
        StringEquals = {
          "token.actions.githubusercontent.com:aud" = "sts.amazonaws.com"
          "token.actions.githubusercontent.com:sub" = "repo:${local.github_owner}@${local.github_owner_id}/${local.github_infra_repo}@${local.github_infra_repo_id}:pull_request"
        }
      }
    }]
  })
}

resource "aws_iam_role_policy" "terraform_plan" {
  name = "${local.team_id}-shared-terraform-plan"
  role = aws_iam_role.terraform_plan.id

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid      = "ListStateBucket"
        Effect   = "Allow"
        Action   = "s3:ListBucket"
        Resource = "arn:aws:s3:::<tfstate_bucket>"
      },
      {
        Sid    = "ReadPlanStateObjects"
        Effect = "Allow"
        Action = "s3:GetObject"
        Resource = [
          "arn:aws:s3:::<tfstate_bucket>/prod/network/terraform.tfstate",
          "arn:aws:s3:::<tfstate_bucket>/prod/data/terraform.tfstate",
          "arn:aws:s3:::<tfstate_bucket>/prod/edge/terraform.tfstate",
          "arn:aws:s3:::<tfstate_bucket>/prod/eks/terraform.tfstate",
          "arn:aws:s3:::<tfstate_bucket>/prod/hybrid/terraform.tfstate",
          "arn:aws:s3:::<tfstate_bucket>/prod/observability/terraform.tfstate",
          "arn:aws:s3:::<tfstate_bucket>/shared/ci/terraform.tfstate"
        ]
      },
      {
        Sid    = "RefreshRegionalResources"
        Effect = "Allow"
        Action = [
          "ec2:Describe*",
          "eks:Describe*",
          "eks:List*",
          "rds:Describe*",
          "rds:ListTagsForResource",
          "elasticache:Describe*",
          "elasticache:ListTagsForResource"
        ]
        Resource = "*"
        Condition = {
          StringEquals = { "aws:RequestedRegion" = var.region }
        }
      },
      {
        Sid    = "RefreshSecrets"
        Effect = "Allow"
        Action = [
          "secretsmanager:DescribeSecret",
          "secretsmanager:GetResourcePolicy",
          "secretsmanager:ListSecretVersionIds"
        ]
        Resource = [
          "arn:aws:secretsmanager:${var.region}:${local.account_id}:secret:${local.team_id}/prod/urlio/expire-links-auth-??????",
          "arn:aws:secretsmanager:${var.region}:${local.account_id}:secret:${local.team_id}/prod/urlio/jwt-??????",
          "arn:aws:secretsmanager:${var.region}:${local.account_id}:secret:${local.team_id}/prod/urlio/slack-webhook/alerts-??????",
          "arn:aws:secretsmanager:${var.region}:${local.account_id}:secret:${local.team_id}/prod/urlio/slack-webhook/deploy-??????",
          "arn:aws:secretsmanager:${var.region}:${local.account_id}:secret:${local.team_id}/prod/urlio/grafana-admin-??????",
        ]
      },
      {
        Sid    = "RefreshAlarmNotifications"
        Effect = "Allow"
        Action = [
          "cloudwatch:DescribeAlarms",
          "cloudwatch:GetDashboard",
          "cloudwatch:ListTagsForResource",
          "sns:GetTopicAttributes",
          "sns:GetSubscriptionAttributes",
          "sns:ListTagsForResource",
          "lambda:GetFunction",
          "lambda:GetFunctionCodeSigningConfig",
          "lambda:GetFunctionConcurrency",
          "lambda:GetFunctionEventInvokeConfig",
          "lambda:GetPolicy",
          "lambda:ListTags",
          "lambda:ListVersionsByFunction",
          "logs:DescribeLogGroups",
          "logs:ListTagsForResource"
        ]
        Resource = "*"
        Condition = {
          StringEquals = { "aws:RequestedRegion" = var.region }
        }
      },
      {
        Sid    = "RefreshScheduledLambdaTriggers"
        Effect = "Allow"
        Action = [
          "events:DescribeRule",
          "events:ListTagsForResource",
          "events:ListTargetsByRule"
        ]
        Resource = "arn:aws:events:${var.region}:${local.account_id}:rule/${local.team_id}-prod-*"
      },
      {
        Sid      = "RefreshClickStatsTable"
        Effect   = "Allow"
        Action   = ["dynamodb:Describe*", "dynamodb:ListTagsOfResource"]
        Resource = "arn:aws:dynamodb:${var.region}:${local.account_id}:table/${local.team_id}-prod-urlio-click-stats"
      },
      {
        Sid    = "RefreshLoadBalancingResources"
        Effect = "Allow"
        Action = [
          "elasticloadbalancing:DescribeCapacityReservation",
          "elasticloadbalancing:DescribeListenerAttributes",
          "elasticloadbalancing:DescribeListeners",
          "elasticloadbalancing:DescribeLoadBalancerAttributes",
          "elasticloadbalancing:DescribeLoadBalancers",
          "elasticloadbalancing:DescribeRules",
          "elasticloadbalancing:DescribeTags",
          "elasticloadbalancing:DescribeTargetGroupAttributes",
          "elasticloadbalancing:DescribeTargetGroups",
          "elasticloadbalancing:DescribeTargetHealth"
        ]
        Resource = "*"
        Condition = {
          StringEquals = { "aws:RequestedRegion" = var.region }
        }
      },
      {
        Sid    = "ReadPublicAMIParameters"
        Effect = "Allow"
        Action = "ssm:GetParameter"
        Resource = [
          "arn:aws:ssm:${var.region}::parameter/aws/service/ami-amazon-linux-latest/al2023-ami-kernel-default-x86_64",
          "arn:aws:ssm:${var.region}::parameter/aws/service/eks/optimized-ami/*/amazon-linux-2023/x86_64/standard/recommended/release_version",
          "arn:aws:ssm:${var.region}::parameter/aws/service/canonical/ubuntu/server/24.04/stable/current/amd64/hvm/ebs-gp3/ami-id"
        ]
      },
      {
        Sid      = "RefreshAppRepository"
        Effect   = "Allow"
        Action   = ["ecr:DescribeRepositories", "ecr:ListTagsForResource"]
        Resource = aws_ecr_repository.app.arn
      },
      {
        Sid    = "RefreshIAMResources"
        Effect = "Allow"
        Action = ["iam:Get*", "iam:List*"]
        Resource = [
          "arn:aws:iam::${local.account_id}:role/${local.team_id}-*",
          "arn:aws:iam::${local.account_id}:instance-profile/${local.team_id}-prod-admin-ec2-profile",
          "arn:aws:iam::${local.account_id}:instance-profile/${local.team_id}-prod-wg-hub-ec2-profile",
          "arn:aws:iam::${local.account_id}:policy/AWSLoadBalancerControllerIAMPolicy",
          "arn:aws:iam::${local.account_id}:policy/*/AWSLoadBalancerControllerIAMPolicy",
          data.aws_iam_openid_connect_provider.github.arn
        ]
      },
      {
        Sid      = "FindIAMResourcesByNameOrURL"
        Effect   = "Allow"
        Action   = ["iam:ListPolicies", "iam:ListOpenIDConnectProviders"]
        Resource = "*"
      },
      {
        Sid    = "RefreshRoute53Resources"
        Effect = "Allow"
        Action = [
          "route53:GetHostedZone",
          "route53:ListHostedZones",
          "route53:ListResourceRecordSets",
          "route53:ListTagsForResource",
        ]
        Resource = "*"
      },
      {
        Sid    = "RefreshACMResources"
        Effect = "Allow"
        Action = [
          "acm:DescribeCertificate",
          "acm:ListCertificates",
          "acm:ListTagsForCertificate",
        ]
        Resource = "*"
      },
      {
        Sid    = "RefreshCloudfrontResources"
        Effect = "Allow"
        Action = [
          "cloudfront:GetCachePolicy",
          "cloudfront:GetDistribution",
          "cloudfront:GetOriginAccessControl",
          "cloudfront:GetOriginRequestPolicy",
          "cloudfront:GetVpcOrigin",
          "cloudfront:ListCachePolicies",
          "cloudfront:ListOriginRequestPolicies",
          "cloudfront:ListTagsForResource",
        ]
        Resource = "*"
      }
    ]
  })
}
