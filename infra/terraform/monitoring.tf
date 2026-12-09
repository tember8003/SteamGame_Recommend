# 서버 바깥(OCI)에서 VM 을 지켜보는 알람. 서버 안 디스코드 알림(ops/status_alert.py)은 서버가 죽으면 같이 죽고,
# UptimeRobot 은 사이트 HTTP 만 본다. 이 알람은 VM 자체가 멈춘 것을 잡는다
# 기준은 1분 평균으로 잡는다. cron 작업이 시작될 때 CPU 가 1~2분 튀는데(1분 최대값 95% 이상, 하루 7분쯤),
# 1분 평균으로는 2026-12 의 7일 동안 80% 를 넘은 적이 없다

resource "oci_ons_notification_topic" "alerts" {
  compartment_id = var.tenancy_ocid
  name           = "playalike-alerts"
  description    = "운영 서버 알람 메일"
}

# 만든 뒤 받은 메일의 확인 링크를 눌러야 알림이 실제로 간다
resource "oci_ons_subscription" "alerts_email" {
  compartment_id = var.tenancy_ocid
  topic_id       = oci_ons_notification_topic.alerts.id
  protocol       = "EMAIL"
  endpoint       = var.alert_email
}

locals {
  app_metric_filter = "resourceId = \"${oci_core_instance.app.id}\""
}

# 에이전트 지표가 5분 넘게 안 오면 VM 이 죽었거나 멈춘 것으로 본다
resource "oci_monitoring_alarm" "app_down" {
  compartment_id        = var.tenancy_ocid
  metric_compartment_id = var.tenancy_ocid
  display_name          = "playalike-app-vm-down"
  namespace             = "oci_computeagent"
  query                 = "CpuUtilization[1m]{${local.app_metric_filter}}.absent()"
  severity              = "CRITICAL"
  pending_duration      = "PT5M"
  body                  = "운영 VM 지표가 5분 넘게 끊겼다. 콘솔에서 인스턴스 상태를 보고, 멈췄으면 재부팅"
  destinations          = [oci_ons_notification_topic.alerts.id]
  is_enabled            = true
  message_format        = "ONS_OPTIMIZED"

  # 해결될 때까지 4시간마다 다시 알린다
  repeat_notification_duration = "PT4H"
}

# 무한 루프나 폭주처럼 CPU 가 오래 꽉 찬 상황만 잡는다. cron 시작 때 1~2분 튀는 것은 15분 조건에 걸리지 않는다
resource "oci_monitoring_alarm" "app_cpu" {
  compartment_id        = var.tenancy_ocid
  metric_compartment_id = var.tenancy_ocid
  display_name          = "playalike-app-cpu-high"
  namespace             = "oci_computeagent"
  query                 = "CpuUtilization[1m]{${local.app_metric_filter}}.mean() > 90"
  severity              = "WARNING"
  pending_duration      = "PT15M"
  body                  = "운영 VM CPU 1분 평균 90% 이상이 15분 넘게 이어진다. top, docker stats 로 원인 프로세스 확인"
  destinations          = [oci_ons_notification_topic.alerts.id]
  is_enabled            = true
  message_format        = "ONS_OPTIMIZED"
}

# 메모리가 오래 꽉 차 있으면 OOM 으로 컨테이너가 죽을 수 있다
# 평소 최고는 GNN 학습 때 약 29%(2026-12 의 7일). 85% 면 거짓 알람 없이 OOM 전에 알 수 있다
resource "oci_monitoring_alarm" "app_memory" {
  compartment_id        = var.tenancy_ocid
  metric_compartment_id = var.tenancy_ocid
  display_name          = "playalike-app-memory-high"
  namespace             = "oci_computeagent"
  query                 = "MemoryUtilization[1m]{${local.app_metric_filter}}.mean() > 85"
  severity              = "WARNING"
  pending_duration      = "PT15M"
  body                  = "운영 VM 메모리 85% 이상이 15분 넘게 이어진다. docker stats 로 어느 컨테이너인지 확인"
  destinations          = [oci_ons_notification_topic.alerts.id]
  is_enabled            = true
  message_format        = "ONS_OPTIMIZED"
}
