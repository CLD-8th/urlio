terraform {
  backend "s3" {
    bucket       = "<tfstate_bucket>"
    key          = "prod/network/terraform.tfstate"
    region       = "ap-northeast-2"
    encrypt      = true
    use_lockfile = true
  }
}
