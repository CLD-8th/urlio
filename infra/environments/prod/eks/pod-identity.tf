# EKS Pod Identity 역할 3종의 공통 신뢰 정책 (pods.eks.amazonaws.com)
data "aws_iam_policy_document" "pod_identity_trust" {
  statement {
    sid     = "AllowEksPodIdentity"
    effect  = "Allow"
    actions = ["sts:AssumeRole", "sts:TagSession"]

    principals {
      type        = "Service"
      identifiers = ["pods.eks.amazonaws.com"]
    }
  }
}

# ---- ① ALB Controller 역할 — 계정 공용 정책 연결
resource "aws_iam_role" "alb_controller" {
  name                 = "${local.name_prefix}-alb-controller-role"
  assume_role_policy   = data.aws_iam_policy_document.pod_identity_trust.json
  permissions_boundary = local.boundary_arn

  tags = { Name = "${local.name_prefix}-alb-controller-role" }
}

resource "aws_iam_role_policy_attachment" "alb_controller" {
  role       = aws_iam_role.alb_controller.name
  policy_arn = data.aws_iam_policy.alb_controller.arn
}

resource "aws_eks_pod_identity_association" "alb_controller" {
  cluster_name    = module.eks.cluster_name
  namespace       = "kube-system"
  service_account = "aws-load-balancer-controller"
  role_arn        = aws_iam_role.alb_controller.arn
}

# ---- ② EBS CSI 역할 — AWS 관리형 V2 · 연결은 main.tf 의 addons.aws-ebs-csi-driver.pod_identity_association
resource "aws_iam_role" "ebs_csi" {
  name                 = "${local.name_prefix}-ebs-csi-role"
  assume_role_policy   = data.aws_iam_policy_document.pod_identity_trust.json
  permissions_boundary = local.boundary_arn

  tags = { Name = "${local.name_prefix}-ebs-csi-role" }
}

# V2 는 경로 service-role/ 이 없음 (V1 만 …/service-role/AmazonEBSCSIDriverPolicy)
resource "aws_iam_role_policy_attachment" "ebs_csi" {
  role       = aws_iam_role.ebs_csi.name
  policy_arn = "arn:aws:iam::aws:policy/AmazonEBSCSIDriverPolicyV2"
}

# ---- ③ 앱 역할 — data 루트의 클릭 통계 테이블 ARN으로 인라인 정책
data "aws_iam_policy_document" "app" {
  statement {
    sid       = "ClickStatsTable"
    effect    = "Allow"
    actions   = ["dynamodb:UpdateItem", "dynamodb:Query"]
    resources = [local.db.events_table_arn]
  }
}

resource "aws_iam_role" "app" {
  name                 = "${local.name_prefix}-urlio-pod-role"
  assume_role_policy   = data.aws_iam_policy_document.pod_identity_trust.json
  permissions_boundary = local.boundary_arn

  tags = { Name = "${local.name_prefix}-urlio-pod-role" }
}

resource "aws_iam_role_policy" "app" {
  name   = "${local.name_prefix}-eks-urlio-pod-policy"
  role   = aws_iam_role.app.id
  policy = data.aws_iam_policy_document.app.json
}

resource "aws_eks_pod_identity_association" "app" {
  cluster_name    = module.eks.cluster_name
  namespace       = "default"
  service_account = "urlio"
  role_arn        = aws_iam_role.app.arn
}
