# Session Manager 접속용 Role — 권한 경계 필수
resource "aws_iam_role" "hub" {
  name                 = "${local.name_prefix}-wg-hub-ec2-role"
  permissions_boundary = local.boundary_arn

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Action    = "sts:AssumeRole"
      Principal = { Service = "ec2.amazonaws.com" }
    }]
  })

  tags = { Name = "${local.name_prefix}-wg-hub-ec2-role" }
}

resource "aws_iam_role_policy_attachment" "hub_ssm" {
  role       = aws_iam_role.hub.name
  policy_arn = "arn:aws:iam::aws:policy/AmazonSSMManagedInstanceCore"
}

resource "aws_iam_instance_profile" "hub" {
  name = "${local.name_prefix}-wg-hub-ec2-profile"
  role = aws_iam_role.hub.name
}

# Security Group — 규칙은 리소스로 분리
resource "aws_security_group" "hub" {
  lifecycle {
    # EC2 기존 연결로 인해 Security Group 교체가 교착 상태에 빠지는 것을 방지
    create_before_destroy = true
  }

  name        = "${local.name_prefix}-wg-hub-sg"
  description = "WireGuard hub"
  vpc_id      = local.net.vpc_id

  tags = { Name = "${local.name_prefix}-wg-hub-sg" }
}

# 인터넷에는 UDP 51820 하나만 허용 · SSH 없음
resource "aws_vpc_security_group_ingress_rule" "hub_wireguard" {
  security_group_id = aws_security_group.hub.id
  description       = "WireGuard"
  ip_protocol       = "udp"
  from_port         = 51820
  to_port           = 51820
  cidr_ipv4         = "0.0.0.0/0"

  tags = { Name = "${local.name_prefix}-wg-hub-wireguard" }
}

resource "aws_vpc_security_group_egress_rule" "hub_all" {
  security_group_id = aws_security_group.hub.id
  description       = "all outbound"
  ip_protocol       = "-1"
  cidr_ipv4         = "0.0.0.0/0"
}

# 허브 EC2 — 다른 주소의 패킷을 전달하므로 Source/Destination Check 해제
resource "aws_instance" "hub" {
  ami                    = nonsensitive(data.aws_ssm_parameter.hub_ami.value)
  instance_type          = var.hub_instance_type
  subnet_id              = local.net.public_subnet_ids[0]
  vpc_security_group_ids = [aws_security_group.hub.id]
  iam_instance_profile   = aws_iam_instance_profile.hub.name
  source_dest_check      = false

  metadata_options {
    http_tokens = "required"
  }

  root_block_device {
    volume_type = "gp3"
    volume_size = 8
    encrypted   = true
  }

  lifecycle {
    ignore_changes = [ami]
  }

  tags = { Name = "${local.name_prefix}-wg-hub" }
}

# 고정 공인 주소 — output 으로 내보내지 않음
resource "aws_eip" "hub" {
  instance = aws_instance.hub.id
  domain   = "vpc"

  tags = { Name = "${local.name_prefix}-wg-hub-eip" }
}
