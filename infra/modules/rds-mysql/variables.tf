variable "identifier" {
  type        = string
  description = "DB 인스턴스 식별자 — 콘솔의 'DB 인스턴스 식별자'"
}

variable "subnet_ids" {
  type        = list(string)
  description = "격리 서브넷 둘 — DB 서브넷 그룹"
}

variable "security_group_ids" {
  type = list(string)
}

variable "db_name" {
  type        = string
  default     = "files"
  description = "초기 스키마 이름 — 운영 RDS 인스턴스 교체 및 데이터 유실 방지를 위해 기존 값(files) 유지"
}

variable "username" {
  type    = string
  default = "admin"
}

variable "engine_version" {
  type    = string
  default = "8.4"
}

variable "instance_class" {
  type    = string
  default = "db.t4g.micro"
}

variable "allocated_storage" {
  type    = number
  default = 20
}

variable "multi_az" {
  type        = bool
  description = "dev 환경에서는 false, prod 환경에서는 true로 설정합니다."
  default     = false
}

variable "backup_retention_period" {
  type    = number
  default = 1
}
