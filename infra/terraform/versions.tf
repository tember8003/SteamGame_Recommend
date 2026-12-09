terraform {
  required_version = ">= 1.12"

  # state 를 PC 밖(버전 관리를 켠 OCI 버킷)에 두고, apply 가 겹치지 않게 lock 객체로 잠근다
  # namespace 는 계정 식별값이라 backend.tfbackend(커밋 안 함)에서 읽는다: terraform init -backend-config=backend.tfbackend
  backend "oci" {
    bucket              = "playalike-tfstate"
    key                 = "playalike/terraform.tfstate"
    region              = "ap-chuncheon-1"
    auth                = "APIKey"
    config_file_profile = "DEFAULT"
  }

  required_providers {
    oci = {
      source  = "oracle/oci"
      version = ">= 6.0"
    }
  }
}

# 인증은 PC 의 ~/.oci/config(DEFAULT 프로필)를 읽는다, 키와 OCID 를 코드에 두지 않으려고
provider "oci" {
  config_file_profile = var.oci_profile
  region              = var.region
}
