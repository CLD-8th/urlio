variable "name_prefix" {
  type        = string
  description = "모든 Name 태그의 앞부분 — 예: team01-prod"
}

variable "vpc_cidr" {
  type        = string
  description = "VPC CIDR 블록 — AWS 콘솔에 이미 있는 VPC와 겹치지 않는 /16 대역"

  validation {
    condition     = can(cidrnetmask(var.vpc_cidr)) && endswith(var.vpc_cidr, "/16")
    error_message = "vpc_cidr는 /16이어야 합니다 (예: 10.211.0.0/16)."
  }
}

variable "azs" {
  type        = list(string)
  description = "가용 영역 두 개 — 순서가 서브넷 접미(a · c)와 번호를 정함"
  default     = ["ap-northeast-2a", "ap-northeast-2c"]
}

variable "enable_nat" {
  type        = bool
  description = "NAT 게이트웨이 생성 여부 — false이면 프라이빗 서브넷에 0.0.0.0/0 경로를 만들지 않습니다 (실습 시간 외 비용 절감)"
  default     = true
}

variable "single_nat" {
  type        = bool
  description = "true이면 NAT 게이트웨이 하나(public-a), false이면 가용 영역마다 하나씩 생성합니다."
  default     = true
}

variable "cluster_name" {
  type        = string
  description = "EKS 클러스터 이름 — 서브넷의 kubernetes.io/cluster/<이름> 태그 값"
}
