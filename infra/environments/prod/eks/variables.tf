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

variable "state_bucket" {
  type        = string
  description = "Terraform remote_state 데이터 소스가 읽는 버킷 이름 (backend.tf 설정과 동일)"
}

variable "kubernetes_version" {
  type    = string
  default = "1.36"
}

variable "node_instance_type" {
  type    = string
  default = "t3.medium"
}

variable "node_desired_size" {
  type        = number
  default     = 2
  description = "최초 생성 시 노드 수 — 이후 축소 및 복구는 CLI로 수행 (모듈이 desired_size 변경을 무시하며 최소 0, 최대 5로 구성)"
}

variable "enable_ecr_endpoint" {
  type        = bool
  default     = false
  description = "ECR 인터페이스 엔드포인트(api 및 dkr) 2개 사용 여부 — 시간당 과금되며 기본값은 false(NAT 경유)"
}

variable "alb_controller_policy_name" {
  type        = string
  default     = "AWSLoadBalancerControllerIAMPolicy"
  description = "계정 공용 고객 관리형 정책 이름 — 담당자가 미리 생성"
}
