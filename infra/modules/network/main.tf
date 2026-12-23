locals {
  # 서브넷 여섯 개를 한 맵으로 — 키가 for_each 의 주소(module.network.aws_subnet.this["public-a"])가 됨
  # 세 번째 옥텟 : public 1 · 2  /  private 11 · 12  /  isolated 21 · 22 (콘솔 VPC 와 같은 규칙)
  subnets = merge(
    { for i, az in var.azs : "public-${substr(az, -1, 1)}" => {
      az = az, tier = "public", index = 1 + i
    } },
    { for i, az in var.azs : "private-${substr(az, -1, 1)}" => {
      az = az, tier = "private", index = 11 + i
    } },
    { for i, az in var.azs : "isolated-${substr(az, -1, 1)}" => {
      az = az, tier = "isolated", index = 21 + i
    } },
  )

  # 계층별 EKS 역할 태그 — 퍼블릭은 인터넷용 LB · 프라이빗은 내부용 LB · 격리는 없음
  tier_tags = {
    public   = { "kubernetes.io/role/elb" = "1" }
    private  = { "kubernetes.io/role/internal-elb" = "1" }
    isolated = {}
  }

  # AZ 끝 글자(a · c) → 번호(0 · 1) — NAT · 라우팅 테이블의 짝을 찾는 데 씀
  az_index = { for i, az in var.azs : substr(az, -1, 1) => i }

  nat_count = var.enable_nat ? (var.single_nat ? 1 : length(var.azs)) : 0
}

resource "aws_vpc" "this" {
  cidr_block           = var.vpc_cidr
  enable_dns_support   = true
  enable_dns_hostnames = true

  tags = { Name = "${var.name_prefix}-vpc" }
}

resource "aws_subnet" "this" {
  for_each = local.subnets

  vpc_id                  = aws_vpc.this.id
  availability_zone       = each.value.az
  cidr_block              = cidrsubnet(var.vpc_cidr, 8, each.value.index)
  map_public_ip_on_launch = false

  tags = merge(
    { Name = "${var.name_prefix}-${each.key}", Tier = each.value.tier },
    local.tier_tags[each.value.tier],
    { "kubernetes.io/cluster/${var.cluster_name}" = "shared" },
  )
}

resource "aws_internet_gateway" "this" {
  vpc_id = aws_vpc.this.id
  tags   = { Name = "${var.name_prefix}-igw" }
}

resource "aws_eip" "nat" {
  count  = local.nat_count
  domain = "vpc"
  tags   = { Name = "${var.name_prefix}-nat-eip-${count.index + 1}" }
}

resource "aws_nat_gateway" "this" {
  count = local.nat_count

  allocation_id = aws_eip.nat[count.index].id
  subnet_id     = aws_subnet.this["public-${substr(var.azs[count.index], -1, 1)}"].id
  tags          = { Name = "${var.name_prefix}-nat-${count.index + 1}" }

  depends_on = [aws_internet_gateway.this]
}

# 퍼블릭 라우팅 테이블 하나 — 0.0.0.0/0 → IGW
resource "aws_route_table" "public" {
  vpc_id = aws_vpc.this.id
  tags   = { Name = "${var.name_prefix}-public-rt" }
}

resource "aws_route" "public_internet" {
  route_table_id         = aws_route_table.public.id
  destination_cidr_block = "0.0.0.0/0"
  gateway_id             = aws_internet_gateway.this.id
}

# 프라이빗 라우팅 테이블은 AZ 마다 하나 — NAT 가 둘일 때 각자 자기 AZ 의 NAT 로
resource "aws_route_table" "private" {
  for_each = { for az in var.azs : substr(az, -1, 1) => az }

  vpc_id = aws_vpc.this.id
  tags   = { Name = "${var.name_prefix}-private-${each.key}-rt" }
}

resource "aws_route" "private_nat" {
  # enable_nat 가 false 면 빈 맵 → 경로 0개 (프라이빗 서브넷이 밖으로 못 나감)
  for_each = { for k, rt in aws_route_table.private : k => rt if var.enable_nat }

  route_table_id         = each.value.id
  destination_cidr_block = "0.0.0.0/0"
  nat_gateway_id         = aws_nat_gateway.this[var.single_nat ? 0 : local.az_index[each.key]].id
}

# 격리 라우팅 테이블 — local 경로만 (0.0.0.0/0 없음)
resource "aws_route_table" "isolated" {
  vpc_id = aws_vpc.this.id
  tags   = { Name = "${var.name_prefix}-isolated-rt" }
}

resource "aws_route_table_association" "this" {
  for_each = local.subnets

  subnet_id = aws_subnet.this[each.key].id
  route_table_id = (
    each.value.tier == "public" ? aws_route_table.public.id :
    each.value.tier == "private" ? aws_route_table.private[substr(each.value.az, -1, 1)].id :
    aws_route_table.isolated.id
  )
}

resource "aws_network_acl" "public" {
  vpc_id = aws_vpc.this.id

  # VPC 내부 인바운드 트래픽 허용
  ingress {
    rule_no    = 100
    action     = "allow"
    protocol   = "-1"
    cidr_block = var.vpc_cidr
    from_port  = 0
    to_port    = 0
  }

  # 443 HTTPS 포트 접근 허용
  ingress {
    rule_no    = 110
    action     = "allow"
    protocol   = "tcp"
    cidr_block = "0.0.0.0/0"
    from_port  = 443
    to_port    = 443
  }

  # 클라이언트 임시 포트 허용 (응답 트래픽)
  ingress {
    rule_no    = 120
    action     = "allow"
    protocol   = "tcp"
    cidr_block = "0.0.0.0/0"
    from_port  = 1024
    to_port    = 65535
  }

  # WireGuard 포트 허용 (51820/UDP)
  ingress {
    rule_no    = 130
    action     = "allow"
    protocol   = "udp"
    cidr_block = "0.0.0.0/0"
    from_port  = 51820
    to_port    = 51820
  }

  # 80 HTTP 포트 접근 허용
  ingress {
    rule_no    = 140
    action     = "allow"
    protocol   = "tcp"
    cidr_block = "0.0.0.0/0"
    from_port  = 80
    to_port    = 80
  }

  # 모든 아웃바운드 허용
  egress {
    rule_no    = 100
    action     = "allow"
    protocol   = "-1"
    cidr_block = "0.0.0.0/0"
    from_port  = 0
    to_port    = 0
  }

  tags = { Name = "${var.name_prefix}-public-nacl" }
}

resource "aws_network_acl_association" "public" {
  for_each = { for key, subnet in local.subnets : key => subnet if subnet.tier == "public" }

  network_acl_id = aws_network_acl.public.id
  subnet_id      = aws_subnet.this[each.key].id
}
