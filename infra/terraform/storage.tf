# DB 덤프를 서버 밖에 두려고 만든 버킷과, Terraform state 를 PC 밖에 두려고 만든 버킷
# Always Free Object Storage 는 20GB. 덤프 약 250MB x 30일 = 약 7.5GB

data "oci_objectstorage_namespace" "this" {
  compartment_id = var.tenancy_ocid
}

locals {
  backup_bucket = "playalike-db-backup"
  state_bucket  = "playalike-tfstate"
}

resource "oci_objectstorage_bucket" "db_backup" {
  # checkov:skip=CKV_OCI_7:객체 이벤트를 받을 규칙과 대상이 없어 켜도 쓰이지 않는다
  # checkov:skip=CKV_OCI_8:서버 권한이 OBJECT_CREATE 뿐이라 덮어쓰기와 삭제가 막혀 있다. 버전 관리를 켜면 30일 삭제 뒤 이전 버전이 남아 무료 용량을 쓴다
  compartment_id = var.tenancy_ocid
  namespace      = data.oci_objectstorage_namespace.this.namespace
  name           = local.backup_bucket
  access_type    = "NoPublicAccess"
  storage_tier   = "Standard"
  versioning     = "Disabled"
}

# 날짜별 덤프라 30일 넘은 것은 자동으로 지운다(무료 용량 안에 머물게)
resource "oci_objectstorage_object_lifecycle_policy" "db_backup" {
  namespace = data.oci_objectstorage_namespace.this.namespace
  bucket    = oci_objectstorage_bucket.db_backup.name

  rules {
    name        = "delete-after-30-days"
    action      = "DELETE"
    is_enabled  = true
    target      = "objects"
    time_amount = 30
    time_unit   = "DAYS"
  }

  # 수명 주기 규칙은 Object Storage 서비스 권한이 먼저 있어야 만들어진다
  depends_on = [oci_identity_policy.objectstorage_lifecycle]
}

# state 가 깨지거나 잘못 덮어써져도 이전 버전으로 되돌릴 수 있게 버전 관리를 켠다
resource "oci_objectstorage_bucket" "tfstate" {
  # checkov:skip=CKV_OCI_7:객체 이벤트를 받을 규칙과 대상이 없어 켜도 쓰이지 않는다
  compartment_id = var.tenancy_ocid
  namespace      = data.oci_objectstorage_namespace.this.namespace
  name           = local.state_bucket
  access_type    = "NoPublicAccess"
  storage_tier   = "Standard"
  versioning     = "Enabled"
}

resource "oci_objectstorage_object_lifecycle_policy" "tfstate" {
  namespace = data.oci_objectstorage_namespace.this.namespace
  bucket    = oci_objectstorage_bucket.tfstate.name

  rules {
    name        = "delete-old-versions-after-30-days"
    action      = "DELETE"
    is_enabled  = true
    target      = "previous-object-versions"
    time_amount = 30
    time_unit   = "DAYS"
  }

  depends_on = [oci_identity_policy.objectstorage_lifecycle]
}
