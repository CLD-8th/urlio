variable "student_id" {
  type = string
}

variable "team_number" {
  type        = string
  description = "태그 값이므로 문자열"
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
  description = "state 버킷 — remote_state 가 읽는 곳 (backend.tf 와 같은 값)"
}

variable "hosted_zone_domain_name" {
  type        = string
  description = "서비스 호스팅 영역(Route 53) 도메인 이름"
  default     = "<base_domain>"
}

variable "wg_cidr" {
  type        = string
  default     = "192.168.200.0/24"
  description = "터널 대역 — VPC · VM · Pod · Service 대역과 겹치지 않는 사설 대역"
}

variable "hub_instance_type" {
  type    = string
  default = "t3.micro"
}

variable "hub_ami_ssm_parameter" {
  type        = string
  default     = "/aws/service/canonical/ubuntu/server/24.04/stable/current/amd64/hvm/ebs-gp3/ami-id"
  description = "허브 EC2 의 AMI ID 를 읽을 SSM 공개 파라미터 (Ubuntu LTS)"
}

variable "onprem_node_ips" {
  type        = list(string)
  default     = ["192.168.200.11", "192.168.200.12"]
  description = "tg-onprem 대상 — 온프레미스 노드의 WireGuard 터널 주소 (기본값은 워커 2대, control 포함 3대 구성 시 tfvars에서 지정)"
}

variable "onprem_node_port" {
  type        = number
  default     = 30080
  description = "온프레미스 urlio Service NodePort"
}
