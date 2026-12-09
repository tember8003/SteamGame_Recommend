# Always Free 범위만 쓰므로 정상이면 지출이 0 이다. 무료 범위를 벗어나는 순간(실수로 만든 유료 자원,
# 무료 한도 변경) 알게 하려고 예산을 1(계정 통화 단위)로 잡고 아주 작은 지출에도 메일을 보낸다
# 통화가 원이든 달러든 같게 동작하도록 금액이 아니라 퍼센트로 건다

resource "oci_budget_budget" "free_tier_guard" {
  compartment_id = var.tenancy_ocid
  target_type    = "COMPARTMENT"
  targets        = [var.tenancy_ocid]
  amount         = 1
  reset_period   = "MONTHLY"
  display_name   = "free-tier-guard"
  description    = "Always Free 범위를 벗어난 지출 감지"
}

# 실제 지출이 생기면 바로
resource "oci_budget_alert_rule" "actual_spend" {
  budget_id      = oci_budget_budget.free_tier_guard.id
  type           = "ACTUAL"
  threshold      = 1
  threshold_type = "PERCENTAGE"
  recipients     = var.alert_email
  display_name   = "actual-spend"
  message        = "OCI 실제 지출이 생겼다. 콘솔 Cost Analysis 에서 어떤 자원인지 확인할 것"
}

# 이번 달 예상 지출이 예산을 넘을 것 같으면 미리
resource "oci_budget_alert_rule" "forecast_spend" {
  budget_id      = oci_budget_budget.free_tier_guard.id
  type           = "FORECAST"
  threshold      = 100
  threshold_type = "PERCENTAGE"
  recipients     = var.alert_email
  display_name   = "forecast-spend"
  message        = "이번 달 OCI 예상 지출이 0 을 넘는다. 유료 자원이 생겼는지 확인할 것"
}
