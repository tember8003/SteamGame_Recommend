# 운영 서버(2026-09-24 오라클 ARM 이전 때 콘솔로 생성). 2026-12 import
# DB 가 이 VM 의 부트 볼륨에 있어서, 다시 만들어지면 데이터를 잃는다. 그래서 prevent_destroy 로
# 삭제나 replace 가 나오는 plan 을 apply 전에 오류로 막는다

data "oci_identity_availability_domains" "all" {
  compartment_id = var.tenancy_ocid
}

resource "oci_core_instance" "app" {
  compartment_id      = var.tenancy_ocid
  availability_domain = data.oci_identity_availability_domains.all.availability_domains[0].name
  fault_domain        = "FAULT-DOMAIN-3"
  display_name        = "instance-20260924-1958"
  shape               = "VM.Standard.A1.Flex"

  shape_config {
    ocpus         = 2
    memory_in_gbs = 12
  }

  source_details {
    source_type             = "image"
    source_id               = var.app_image_id
    boot_volume_size_in_gbs = "47"
    boot_volume_vpus_per_gb = "10"
  }

  create_vnic_details {
    subnet_id                 = oci_core_subnet.public.id
    display_name              = "instance-20260924-1958"
    hostname_label            = "instance-20260924-1958"
    private_ip                = "10.0.0.242"
    assign_public_ip          = "true"
    assign_ipv6ip             = false
    assign_private_dns_record = false
    skip_source_dest_check    = false
    nsg_ids                   = []
  }

  # 부트 볼륨과 VM 사이 전송 암호화는 콘솔 생성 때부터 켜져 있다. import 정리 때 빠져 Checkov(CKV_OCI_4)가 꺼진 것으로 봐서 실제 값을 적음
  launch_options {
    boot_volume_type                    = "PARAVIRTUALIZED"
    firmware                            = "UEFI_64"
    network_type                        = "PARAVIRTUALIZED"
    is_pv_encryption_in_transit_enabled = true
  }

  # 옛 IMDS v1 엔드포인트를 막아 둔 상태(SSRF 로 메타데이터를 읽는 공격을 줄임)
  instance_options {
    are_legacy_imds_endpoints_disabled = true
  }

  availability_config {
    is_live_migration_preferred = false
    recovery_action             = "RESTORE_INSTANCE"
  }

  agent_config {
    are_all_plugins_disabled = false
    is_management_disabled   = false
    is_monitoring_disabled   = false

    plugins_config {
      name          = "Vulnerability Scanning"
      desired_state = "DISABLED"
    }
    plugins_config {
      name          = "OS Management Hub Agent"
      desired_state = "DISABLED"
    }
    plugins_config {
      name          = "Management Agent"
      desired_state = "DISABLED"
    }
    plugins_config {
      name          = "Custom Logs Monitoring"
      desired_state = "ENABLED"
    }
    plugins_config {
      name          = "Compute RDMA GPU Monitoring"
      desired_state = "DISABLED"
    }
    plugins_config {
      name          = "Compute Instance Run Command"
      desired_state = "ENABLED"
    }
    plugins_config {
      name          = "Compute Instance Monitoring"
      desired_state = "ENABLED"
    }
    plugins_config {
      name          = "Compute HPC RDMA Auto-Configuration"
      desired_state = "DISABLED"
    }
    plugins_config {
      name          = "Compute HPC RDMA Authentication"
      desired_state = "DISABLED"
    }
    plugins_config {
      name          = "Cloud Guard Workload Protection"
      desired_state = "ENABLED"
    }
    plugins_config {
      name          = "Block Volume Management"
      desired_state = "DISABLED"
    }
    # Bastion 서비스로 접속하려면 ENABLED 로 바꿔야 한다(접속 경로 작업 때)
    plugins_config {
      name          = "Bastion"
      desired_state = "DISABLED"
    }
  }

  lifecycle {
    prevent_destroy = true
    # metadata(SSH 공개 키)는 생성 때만 쓰이고 서버 안 authorized_keys 가 실제 값이라 코드로 관리하지 않는다
    ignore_changes = [
      defined_tags,
      freeform_tags,
      metadata,
      create_vnic_details[0].defined_tags,
      create_vnic_details[0].freeform_tags,
    ]
  }
}

# 예약 공인 IP: 인스턴스를 다시 만들어도 같은 주소를 유지하려고 따로 둔 IP(DNS 가 이 주소를 가리킨다)
data "oci_core_vnic_attachments" "app" {
  compartment_id = var.tenancy_ocid
  instance_id    = oci_core_instance.app.id
}

data "oci_core_private_ips" "app" {
  vnic_id = data.oci_core_vnic_attachments.app.vnic_attachments[0].vnic_id
}

resource "oci_core_public_ip" "app" {
  compartment_id = var.tenancy_ocid
  lifetime       = "RESERVED"
  display_name   = "playalike-public-ip"
  private_ip_id  = data.oci_core_private_ips.app.private_ips[0].id

  lifecycle {
    prevent_destroy = true
    ignore_changes  = [defined_tags, freeform_tags]
  }
}
