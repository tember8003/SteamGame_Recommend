variable "oci_profile" {
  description = "~/.oci/config 의 프로필 이름"
  type        = string
  default     = "DEFAULT"
}

variable "region" {
  type    = string
  default = "ap-chuncheon-1"
}

variable "tenancy_ocid" {
  description = "모든 자원이 root compartment(tenancy)에 있다"
  type        = string
}

variable "alert_email" {
  description = "Budget, Monitoring 알림을 받을 메일(공개 저장소라 tfvars 에만 둔다)"
  type        = string
}

variable "app_image_id" {
  description = "운영 인스턴스를 만들 때 쓴 Ubuntu 24.04 Minimal aarch64 플랫폼 이미지 OCID"
  type        = string
}

# 콘솔로 만든 기존 자원을 state 로 가져올 때만 쓴다, 값은 terraform.tfvars(커밋하지 않음)에 둔다
variable "import_ids" {
  type = map(string)
}
