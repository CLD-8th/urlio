variable "name_prefix" {
  type = string
}

variable "vpc_id" {
  type = string
}

variable "db_port" {
  type    = number
  default = 3306
}

variable "cache_port" {
  type    = number
  default = 6379
}

variable "extra_db_sources" {
  type        = list(string)
  description = "db-sg 3306 의 추가 소스 SG ID 목록 — 지금은 비움 · 클러스터 SG 는 EKS 루트가 별도 규칙으로 붙임"
  default     = []
}
