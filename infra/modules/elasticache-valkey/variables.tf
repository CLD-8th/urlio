variable "name" {
  type        = string
  description = "복제 그룹 ID — 콘솔의 '캐시 이름'"
}

variable "subnet_ids" {
  type = list(string)
}

variable "security_group_ids" {
  type = list(string)
}

variable "node_type" {
  type    = string
  default = "cache.t4g.micro"
}

variable "engine_version" {
  type        = string
  description = "Valkey 메이저.마이너 — 콘솔 '엔진 버전 기본(최신)' 과 같은 8.x 계열"
  default     = "8.0"
}

variable "num_cache_clusters" {
  type        = number
  description = "노드 수(기본 노드와 복제본 합계) — dev 환경은 1, prod 환경은 2(자동 장애 조치)"
  default     = 1
}
