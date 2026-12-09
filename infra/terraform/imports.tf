# 2026-12 콘솔로 만든 기존 자원을 state 로 가져온다
# 이름(main, public 등)은 코드 안 이름이고 실제 자원의 표시 이름은 바꾸지 않는다
# 이미 state 에 있는 자원에는 아무 일도 하지 않는다. 어떻게 가져왔는지 남기려고 지우지 않는다

import {
  to = oci_core_vcn.main
  id = var.import_ids["vcn"]
}

import {
  to = oci_core_subnet.public
  id = var.import_ids["subnet_public"]
}

import {
  to = oci_core_subnet.private
  id = var.import_ids["subnet_private"]
}

import {
  to = oci_core_security_list.public
  id = var.import_ids["sl_default"]
}

import {
  to = oci_core_security_list.private
  id = var.import_ids["sl_private"]
}

import {
  to = oci_core_route_table.public
  id = var.import_ids["rt_default"]
}

import {
  to = oci_core_route_table.private
  id = var.import_ids["rt_private"]
}

import {
  to = oci_core_internet_gateway.main
  id = var.import_ids["internet_gateway"]
}

import {
  to = oci_core_nat_gateway.main
  id = var.import_ids["nat_gateway"]
}

import {
  to = oci_core_service_gateway.main
  id = var.import_ids["service_gateway"]
}

import {
  to = oci_core_dhcp_options.main
  id = var.import_ids["dhcp_options"]
}

import {
  to = oci_core_instance.app
  id = var.import_ids["instance"]
}

import {
  to = oci_core_public_ip.app
  id = var.import_ids["reserved_ip"]
}
