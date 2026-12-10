# 2026-05 Sureing 때 콘솔 마법사로 만든 VCN 을 그대로 쓴다(이름도 그때 것). 2026-12 import
# Oracle-Tags(생성자, 생성 시각)와 마법사가 붙인 freeform 태그는 OCI 가 관리하는 값이라 코드에 두지 않는다

data "oci_core_services" "all" {
  filter {
    name   = "name"
    values = ["All .* Services In Oracle Services Network"]
    regex  = true
  }
}

resource "oci_core_vcn" "main" {
  compartment_id = var.tenancy_ocid
  cidr_blocks    = ["10.0.0.0/16"]
  display_name   = "sureing-vcn"
  dns_label      = "sureingvcn"
  is_ipv6enabled = false

  lifecycle {
    prevent_destroy = true
    ignore_changes  = [defined_tags, freeform_tags]
  }
}

resource "oci_core_internet_gateway" "main" {
  compartment_id = var.tenancy_ocid
  vcn_id         = oci_core_vcn.main.id
  display_name   = "Internet gateway-sureing-vcn"
  enabled        = true

  lifecycle {
    ignore_changes = [defined_tags, freeform_tags]
  }
}

# private 서브넷용, 지금 쓰는 인스턴스는 없다
resource "oci_core_nat_gateway" "main" {
  compartment_id = var.tenancy_ocid
  vcn_id         = oci_core_vcn.main.id
  display_name   = "NAT gateway-sureing-vcn"
  block_traffic  = false

  lifecycle {
    ignore_changes = [defined_tags, freeform_tags]
  }
}

resource "oci_core_service_gateway" "main" {
  compartment_id = var.tenancy_ocid
  vcn_id         = oci_core_vcn.main.id
  display_name   = "Service gateway-sureing-vcn"

  services {
    service_id = data.oci_core_services.all.services[0].id
  }

  lifecycle {
    ignore_changes = [defined_tags, freeform_tags]
  }
}

resource "oci_core_dhcp_options" "main" {
  compartment_id   = var.tenancy_ocid
  vcn_id           = oci_core_vcn.main.id
  display_name     = "Default DHCP Options for sureing-vcn"
  domain_name_type = "CUSTOM_DOMAIN"

  options {
    type                = "SearchDomain"
    search_domain_names = ["sureingvcn.oraclevcn.com"]
  }

  options {
    type        = "DomainNameServer"
    server_type = "VcnLocalPlusInternet"
  }

  lifecycle {
    ignore_changes = [defined_tags, freeform_tags]
  }
}

resource "oci_core_route_table" "public" {
  compartment_id = var.tenancy_ocid
  vcn_id         = oci_core_vcn.main.id
  display_name   = "default route table for sureing-vcn"

  route_rules {
    destination       = "0.0.0.0/0"
    destination_type  = "CIDR_BLOCK"
    network_entity_id = oci_core_internet_gateway.main.id
  }

  lifecycle {
    ignore_changes = [defined_tags, freeform_tags]
  }
}

resource "oci_core_route_table" "private" {
  compartment_id = var.tenancy_ocid
  vcn_id         = oci_core_vcn.main.id
  display_name   = "route table for private private subnet-sureing-vcn"

  route_rules {
    destination       = "0.0.0.0/0"
    destination_type  = "CIDR_BLOCK"
    network_entity_id = oci_core_nat_gateway.main.id
  }

  route_rules {
    destination       = data.oci_core_services.all.services[0].cidr_block
    destination_type  = "SERVICE_CIDR_BLOCK"
    network_entity_id = oci_core_service_gateway.main.id
  }

  lifecycle {
    ignore_changes = [defined_tags, freeform_tags]
  }
}

# 운영 서버가 있는 서브넷의 바깥 방화벽. import 시점 규칙을 그대로 옮긴 것이다
# 8080 두 개(Sureing 백엔드용, 지금 안 씀)와 22(전체 공개)는 이후 NSG 작업에서 정리한다
resource "oci_core_security_list" "public" {
  # checkov:skip=CKV_OCI_17:stateful 은 응답 트래픽을 자동으로 허용한다. stateless 로 바꾸면 응답 규칙을 따로 열어야 해 실수 여지가 커진다
  compartment_id = var.tenancy_ocid
  vcn_id         = oci_core_vcn.main.id
  display_name   = "Default Security List for sureing-vcn"

  egress_security_rules {
    destination      = "0.0.0.0/0"
    destination_type = "CIDR_BLOCK"
    protocol         = "all"
    stateless        = false
  }

  ingress_security_rules {
    description = "Sureing backend API"
    protocol    = "6"
    source      = "0.0.0.0/0"
    source_type = "CIDR_BLOCK"
    stateless   = false
    tcp_options {
      min = 8080
      max = 8080
    }
  }

  ingress_security_rules {
    description = "http setting"
    protocol    = "6"
    source      = "0.0.0.0/0"
    source_type = "CIDR_BLOCK"
    stateless   = false
    tcp_options {
      min = 80
      max = 80
    }
  }

  ingress_security_rules {
    description = "https setting"
    protocol    = "6"
    source      = "0.0.0.0/0"
    source_type = "CIDR_BLOCK"
    stateless   = false
    tcp_options {
      min = 443
      max = 443
    }
  }

  ingress_security_rules {
    protocol    = "1"
    source      = "10.0.0.0/16"
    source_type = "CIDR_BLOCK"
    stateless   = false
    icmp_options {
      type = 3
      code = -1
    }
  }

  # Path MTU discovery 용(fragmentation needed)
  ingress_security_rules {
    protocol    = "1"
    source      = "0.0.0.0/0"
    source_type = "CIDR_BLOCK"
    stateless   = false
    icmp_options {
      type = 3
      code = 4
    }
  }

  ingress_security_rules {
    protocol    = "6"
    source      = "0.0.0.0/0"
    source_type = "CIDR_BLOCK"
    stateless   = false
    tcp_options {
      min = 22
      max = 22
    }
  }

  ingress_security_rules {
    protocol    = "6"
    source      = "0.0.0.0/0"
    source_type = "CIDR_BLOCK"
    stateless   = false
    tcp_options {
      min = 8080
      max = 8080
    }
  }

  lifecycle {
    ignore_changes = [defined_tags, freeform_tags]
  }
}

resource "oci_core_security_list" "private" {
  # checkov:skip=CKV_OCI_17:stateful 은 응답 트래픽을 자동으로 허용한다. stateless 로 바꾸면 응답 규칙을 따로 열어야 해 실수 여지가 커진다
  compartment_id = var.tenancy_ocid
  vcn_id         = oci_core_vcn.main.id
  display_name   = "security list for private subnet-sureing-vcn"

  egress_security_rules {
    destination      = "0.0.0.0/0"
    destination_type = "CIDR_BLOCK"
    protocol         = "all"
    stateless        = false
  }

  ingress_security_rules {
    protocol    = "1"
    source      = "10.0.0.0/16"
    source_type = "CIDR_BLOCK"
    stateless   = false
    icmp_options {
      type = 3
      code = -1
    }
  }

  ingress_security_rules {
    protocol    = "1"
    source      = "0.0.0.0/0"
    source_type = "CIDR_BLOCK"
    stateless   = false
    icmp_options {
      type = 3
      code = 4
    }
  }

  ingress_security_rules {
    protocol    = "6"
    source      = "10.0.0.0/16"
    source_type = "CIDR_BLOCK"
    stateless   = false
    tcp_options {
      min = 22
      max = 22
    }
  }

  lifecycle {
    ignore_changes = [defined_tags, freeform_tags]
  }
}

resource "oci_core_subnet" "public" {
  compartment_id             = var.tenancy_ocid
  vcn_id                     = oci_core_vcn.main.id
  cidr_block                 = "10.0.0.0/24"
  display_name               = "public subnet-sureing-vcn"
  dns_label                  = "sub05161323470"
  dhcp_options_id            = oci_core_dhcp_options.main.id
  route_table_id             = oci_core_route_table.public.id
  security_list_ids          = [oci_core_security_list.public.id]
  prohibit_internet_ingress  = false
  prohibit_public_ip_on_vnic = false

  lifecycle {
    prevent_destroy = true
    ignore_changes  = [defined_tags, freeform_tags]
  }
}

resource "oci_core_subnet" "private" {
  compartment_id             = var.tenancy_ocid
  vcn_id                     = oci_core_vcn.main.id
  cidr_block                 = "10.0.1.0/24"
  display_name               = "private subnet-sureing-vcn"
  dns_label                  = "sub05161323471"
  dhcp_options_id            = oci_core_dhcp_options.main.id
  route_table_id             = oci_core_route_table.private.id
  security_list_ids          = [oci_core_security_list.private.id]
  prohibit_internet_ingress  = true
  prohibit_public_ip_on_vnic = true

  lifecycle {
    ignore_changes = [defined_tags, freeform_tags]
  }
}
