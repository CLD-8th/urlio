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
  description = "network 루트의 Terraform 상태 파일이 저장된 버킷 이름 — <tfstate_bucket>"
}

variable "db_instance_class" {
  type    = string
  default = "db.t4g.micro"
}

variable "db_multi_az" {
  type    = bool
  default = false
}

variable "cache_node_type" {
  type    = string
  default = "cache.t4g.micro"
}

variable "cache_num_nodes" {
  type    = number
  default = 1
}
