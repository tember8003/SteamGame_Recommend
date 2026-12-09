terraform {
  required_version = ">= 1.6"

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
