# 서버가 API 키 없이 OCI 를 부르도록 Instance Principal 을 쓴다(AWS 의 EC2 IAM Role 과 같은 개념)
# 서버에 키 파일이 없으니 서버가 털려도 키가 새지 않고, 권한은 아래 정책 범위로만 제한된다

resource "oci_identity_dynamic_group" "backup_writer" {
  compartment_id = var.tenancy_ocid
  name           = "playalike-backup-writer"
  description    = "DB 덤프를 백업 버킷에 올리는 운영 서버"
  matching_rule  = "instance.id = '${oci_core_instance.app.id}'"
}

# 새 객체 만들기만 허용한다. 덮어쓰기, 삭제, 읽기는 주지 않아서
# 서버를 장악한 공격자도 이미 올라간 백업을 지우거나 바꿀 수 없다
resource "oci_identity_policy" "backup_writer" {
  compartment_id = var.tenancy_ocid
  name           = "playalike-backup-writer"
  description    = "운영 서버는 백업 버킷에 새 덤프를 올리기만 한다"
  statements = [
    "Allow dynamic-group ${oci_identity_dynamic_group.backup_writer.name} to manage objects in tenancy where all {target.bucket.name = '${local.backup_bucket}', request.permission = 'OBJECT_CREATE'}",
  ]
}

# 수명 주기 규칙(오래된 객체 자동 삭제)을 Object Storage 서비스가 대신 실행하려면 필요한 권한
resource "oci_identity_policy" "objectstorage_lifecycle" {
  compartment_id = var.tenancy_ocid
  name           = "objectstorage-lifecycle"
  description    = "Object Storage 수명 주기 규칙이 두 버킷의 오래된 객체를 지우게 한다"
  statements = [
    "Allow service objectstorage-${var.region} to manage object-family in tenancy where any {target.bucket.name = '${local.backup_bucket}', target.bucket.name = '${local.state_bucket}'}",
  ]
}
