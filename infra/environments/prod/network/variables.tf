variable "team_number" {
  type        = string
  description = "프로젝트 3 팀 번호. 리소스 접두사는 team0N, Team 태그는 3N 형식으로 구성합니다."

  validation {
    condition     = contains(["1", "2", "3", "4", "5"], var.team_number)
    error_message = "팀 번호는 1~5 중 배정된 값이어야 합니다."
  }
}

variable "student_id" {
  type        = string
  description = "Owner 태그에 사용할 학생 ID."
}

variable "environment" {
  type    = string
  default = "prod"
}

variable "region" {
  type    = string
  default = "ap-northeast-2"
}

variable "vpc_cidr" {
  type        = string
  description = "VPC CIDR (예: 10.211.0.0/16)"

  validation {
    condition = lookup({
      "1" = "10.211.0.0/16"
      "2" = "10.212.0.0/16"
      "3" = "10.213.0.0/16"
      "4" = "10.214.0.0/16"
      "5" = "10.215.0.0/16"
    }, var.team_number, "") == var.vpc_cidr
    error_message = "vpc_cidr는 규칙서에서 team_number에 할당된 /16 CIDR과 일치해야 합니다."
  }
}

variable "enable_nat" {
  type        = bool
  description = "실습 시간 true · 실습 시간 외 false"
  default     = true
}

variable "single_nat" {
  type        = bool
  description = "가용 영역별로 하나씩 NAT 게이트웨이를 사용하는 대신 하나만 사용"
  default     = true
}
