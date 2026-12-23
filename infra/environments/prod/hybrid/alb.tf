# ALB 보안 그룹 — CloudFront VPC origin에서 HTTPS만 허용
resource "aws_security_group" "alb" {
  name        = "${local.name_prefix}-alb-sg"
  description = "ALB for urlio (onprem and EKS)"
  vpc_id      = local.net.vpc_id

  tags = { Name = "${local.name_prefix}-alb-sg", Owner = "<owner_id>" }
}

resource "aws_vpc_security_group_ingress_rule" "alb_https" {
  security_group_id            = aws_security_group.alb.id
  referenced_security_group_id = data.aws_security_group.cloudfront_vpc_origin.id
  ip_protocol                  = "tcp"
  from_port                    = 443
  to_port                      = 443
}

resource "aws_vpc_security_group_egress_rule" "alb_all" {
  security_group_id = aws_security_group.alb.id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "-1"
}

resource "aws_lb" "app" {
  lifecycle {
    create_before_destroy = false
  }
  name               = "${local.name_prefix}-alb"
  load_balancer_type = "application"
  internal           = true
  # 형식이 잘못된 헤더는 대상에 전달하지 않음
  drop_invalid_header_fields = true
  security_groups            = [aws_security_group.alb.id]
  subnets                    = local.net.private_subnet_ids

  tags = { Name = "${local.name_prefix}-alb", Owner = "<owner_id>" }
}

resource "aws_cloudfront_vpc_origin" "app" {
  vpc_origin_endpoint_config {
    name                   = "${local.name_prefix}-alb"
    arn                    = aws_lb.app.arn
    http_port              = 80
    https_port             = 443
    origin_protocol_policy = "https-only"

    origin_ssl_protocols {
      items    = ["TLSv1.2"]
      quantity = 1
    }
  }
}

data "aws_security_group" "cloudfront_vpc_origin" {
  name   = "CloudFront-VPCOrigins-Service-SG"
  vpc_id = local.net.vpc_id

  depends_on = [aws_cloudfront_vpc_origin.app]
}

# 대상 그룹 — EKS(TargetGroupBinding이 Pod IP 등록) / 온프레미스(터널 너머 IP, 연결 후 등록)
resource "aws_lb_target_group" "eks" {
  name        = "${local.name_prefix}-tg-eks"
  vpc_id      = local.net.vpc_id
  target_type = "ip"
  protocol    = "HTTP"
  port        = 8080

  health_check {
    path                = "/actuator/health/readiness"
    matcher             = "200"
    interval            = 15
    healthy_threshold   = 2
    unhealthy_threshold = 2
  }

  tags = { Name = "${local.name_prefix}-tg-eks", Owner = "<owner_id>" }
}

resource "aws_lb_target_group" "onprem" {
  name        = "${local.name_prefix}-tg-onprem"
  vpc_id      = local.net.vpc_id
  target_type = "ip"
  protocol    = "HTTP"
  port        = 8080

  health_check {
    path                = "/actuator/health/readiness"
    matcher             = "200"
    interval            = 15
    healthy_threshold   = 2
    unhealthy_threshold = 2
  }

  tags = { Name = "${local.name_prefix}-tg-onprem", Owner = "<owner_id>" }
}

resource "aws_lb_listener" "https" {
  load_balancer_arn = aws_lb.app.arn
  port              = 443
  protocol          = "HTTPS"
  ssl_policy        = "ELBSecurityPolicy-TLS13-1-2-2021-06"
  certificate_arn   = module.acm.acm_certificate_arn

  default_action {
    type = "fixed-response"
    fixed_response {
      content_type = "text/plain"
      status_code  = "404"
    }
  }
}

# 가중치 규칙 — 평시 온프레미스:EKS = 0:100. 전환 Lambda가 바꾸므로 action은 Terraform이 되돌리지 않음
resource "aws_lb_listener_rule" "weighted" {
  listener_arn = aws_lb_listener.https.arn
  priority     = 10

  condition {
    path_pattern {
      values = ["/*"]
    }
  }

  action {
    type = "forward"
    forward {
      target_group {
        arn    = aws_lb_target_group.onprem.arn
        weight = 0
      }
      target_group {
        arn    = aws_lb_target_group.eks.arn
        weight = 100
      }
    }
  }

  lifecycle {
    ignore_changes = [action]
  }
}

# ALB → 허브 → 터널 → 온프레미스 NodePort. 허브가 포워딩하는 트래픽도 허브 SG를 통과해야 함
resource "aws_vpc_security_group_ingress_rule" "hub_from_alb" {
  security_group_id            = aws_security_group.hub.id
  referenced_security_group_id = aws_security_group.alb.id
  ip_protocol                  = "tcp"
  from_port                    = 30080
  to_port                      = 30080

  tags = { Name = "${local.name_prefix}-hub-from-alb", Owner = "<owner_id>" }
}

# 내부 API와 Actuator 경로는 외부에서 404로 응답 — 가중치 규칙보다 먼저 평가
resource "aws_lb_listener_rule" "block_internal" {
  depends_on = [aws_lb_listener_rule.weighted]

  listener_arn = aws_lb_listener.https.arn
  priority     = 1

  condition {
    path_pattern {
      values = ["/internal/*", "/actuator", "/actuator/*"]
    }
  }

  action {
    type = "fixed-response"
    fixed_response {
      content_type = "text/plain"
      status_code  = "404"
    }
  }

  tags = { Name = "${local.name_prefix}-block-internal", Owner = "<owner_id>" }
}

# 온프레미스 노드(터널 주소:NodePort)를 tg-onprem에 등록. VPC 밖 IP라 availability_zone = "all"
resource "aws_lb_target_group_attachment" "onprem" {
  for_each = toset(var.onprem_node_ips)

  target_group_arn  = aws_lb_target_group.onprem.arn
  target_id         = each.value
  port              = var.onprem_node_port
  availability_zone = "all"
}
