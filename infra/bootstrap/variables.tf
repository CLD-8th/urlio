variable "team_number" {
  type        = string
  description = "프로젝트 3 팀 번호. 리소스 접두사는 team0N, Team 태그는 3N 형식으로 구성합니다."
}

variable "student_id" {
  type        = string
  description = "Owner 태그에 사용할 학생 ID."
}

variable "environment" {
  type    = string
  default = "shared"
}

variable "region" {
  type    = string
  default = "ap-northeast-2"
}

variable "bucket_date" {
  type    = string
  default = "20261130"
}

variable "admin_users" {
  type    = list(string)
  default = ["<student_id>"]
}
