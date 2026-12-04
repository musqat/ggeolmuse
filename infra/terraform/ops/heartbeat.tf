# Alertmanager 바깥 확인(늘 울리는 Watchdog 을 1분마다 웹훅으로 받아 셈)과 critical 문자
# 웹훅 입구는 HTTP API → EventBridge, 주소는 토큰 경로라 Secrets Manager 에만(출력 alertmanager_webhook_urls)
# 사이트 확인이 도는 5분 구간에 10분 연속 heartbeat 가 없으면 이메일 · 문자 · 슬랙

locals {
  # 토큰이 있는지만 민감 표시를 벗김(for_each 키는 경로 이름)
  heartbeat_enabled   = local.uptime_enabled && nonsensitive(var.alertmanager_webhook_token != "")
  heartbeat_source    = "${var.project_name}.alertmanager"
  alertmanager_routes = local.heartbeat_enabled ? toset(["heartbeat", "critical"]) : toset([])
  # 가동 시간 구간을 가르는 사이트 확인 규칙 하나
  heartbeat_gate_rule = local.heartbeat_enabled ? values(aws_cloudwatch_event_rule.uptime)[0].name : ""

  heartbeat_notices = local.heartbeat_enabled ? {
    down = { state = ["ALARM"], previous = ["OK", "INSUFFICIENT_DATA"], text = "Alertmanager heartbeat 끊김 · 클러스터 안 알림이 멈췄을 수 있음" }
    up   = { state = ["OK"], previous = ["ALARM"], text = "Alertmanager heartbeat 복구" }
  } : {}
}

# critical 알림 · heartbeat 끊김을 받는 문자 토픽
resource "aws_sns_topic" "critical" {
  name = "${var.project_name}-critical"

  tags = {
    Name        = "${var.project_name}-critical"
    Environment = var.environment
    ManagedBy   = "terraform"
  }
}

# EventBridge 규칙이 문자 토픽에 발행
resource "aws_sns_topic_policy" "critical" {
  arn = aws_sns_topic.critical.arn

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect    = "Allow"
        Principal = { Service = ["events.amazonaws.com", "cloudwatch.amazonaws.com"] }
        Action    = "sns:Publish"
        Resource  = aws_sns_topic.critical.arn
        Condition = {
          StringEquals = { "aws:SourceAccount" = data.aws_caller_identity.current.account_id }
        }
      }
    ]
  })
}

# 문자 구독(번호가 없으면 만들지 않음)
resource "aws_sns_topic_subscription" "critical_sms" {
  count = nonsensitive(var.critical_sms_number == "") ? 0 : 1

  topic_arn = aws_sns_topic.critical.arn
  protocol  = "sms"
  endpoint  = var.critical_sms_number
}

resource "aws_apigatewayv2_api" "alertmanager" {
  count = local.heartbeat_enabled ? 1 : 0

  name          = "${var.project_name}-alertmanager"
  description   = "Alertmanager webhook to EventBridge"
  protocol_type = "HTTP"

  tags = {
    Name        = "${var.project_name}-alertmanager"
    Environment = var.environment
    ManagedBy   = "terraform"
  }
}

# HTTP API 가 기본 버스에 이벤트를 넣을 때 쓰는 역할
resource "aws_iam_role" "alertmanager_ingest" {
  count = local.heartbeat_enabled ? 1 : 0

  name        = "${var.project_name}-alertmanager-ingest-role"
  description = "Role for the Alertmanager webhook API to put events"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect    = "Allow"
        Principal = { Service = "apigateway.amazonaws.com" }
        Action    = "sts:AssumeRole"
        Condition = {
          StringEquals = { "aws:SourceAccount" = data.aws_caller_identity.current.account_id }
        }
      }
    ]
  })

  tags = {
    Name        = "${var.project_name}-alertmanager-ingest-role"
    Environment = var.environment
    ManagedBy   = "terraform"
  }
}

resource "aws_iam_role_policy" "alertmanager_ingest" {
  count = local.heartbeat_enabled ? 1 : 0

  name = "${var.project_name}-alertmanager-ingest-policy"
  role = aws_iam_role.alertmanager_ingest[0].id

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect    = "Allow"
        Action    = "events:PutEvents"
        Resource  = local.uptime_event_bus_arn
        Condition = { StringEquals = { "events:source" = local.heartbeat_source } }
      }
    ]
  })
}

# 웹훅 본문을 경로 이름의 이벤트로
resource "aws_apigatewayv2_integration" "alertmanager" {
  for_each = local.alertmanager_routes

  api_id                 = aws_apigatewayv2_api.alertmanager[0].id
  integration_type       = "AWS_PROXY"
  integration_subtype    = "EventBridge-PutEvents"
  credentials_arn        = aws_iam_role.alertmanager_ingest[0].arn
  payload_format_version = "1.0"

  request_parameters = {
    Source     = local.heartbeat_source
    DetailType = each.key
    Detail     = "$request.body"
  }
}

resource "aws_apigatewayv2_route" "alertmanager" {
  for_each = local.alertmanager_routes

  api_id    = aws_apigatewayv2_api.alertmanager[0].id
  route_key = "POST /${var.alertmanager_webhook_token}/${each.key}"
  target    = "integrations/${aws_apigatewayv2_integration.alertmanager[each.key].id}"
}

# 주소가 새도 문자가 쏟아지지 않게 초당 1건
resource "aws_apigatewayv2_stage" "alertmanager" {
  count = local.heartbeat_enabled ? 1 : 0

  api_id      = aws_apigatewayv2_api.alertmanager[0].id
  name        = "$default"
  auto_deploy = true

  default_route_settings {
    throttling_rate_limit  = 1
    throttling_burst_limit = 5
  }

  tags = {
    Name        = "${var.project_name}-alertmanager"
    Environment = var.environment
    ManagedBy   = "terraform"
  }
}

# heartbeat 규칙의 대상(호출 수가 알람의 값, 하루만 보관)
resource "aws_cloudwatch_log_group" "heartbeat" {
  count = local.heartbeat_enabled ? 1 : 0

  name              = "/aws/events/${var.project_name}-alertmanager-heartbeat"
  retention_in_days = 1

  tags = {
    Name        = "${var.project_name}-alertmanager-heartbeat"
    Environment = var.environment
    ManagedBy   = "terraform"
  }
}

resource "aws_cloudwatch_log_resource_policy" "heartbeat" {
  count = local.heartbeat_enabled ? 1 : 0

  policy_name = "${var.project_name}-alertmanager-heartbeat"
  policy_document = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect    = "Allow"
        Principal = { Service = "events.amazonaws.com" }
        Action    = ["logs:CreateLogStream", "logs:PutLogEvents"]
        Resource  = "${aws_cloudwatch_log_group.heartbeat[0].arn}:*"
      }
    ]
  })
}

resource "aws_cloudwatch_event_rule" "alertmanager_heartbeat" {
  count = local.heartbeat_enabled ? 1 : 0

  name        = "${var.project_name}-alertmanager-heartbeat"
  description = "Alertmanager Watchdog heartbeat"

  event_pattern = jsonencode({
    source        = [local.heartbeat_source]
    "detail-type" = ["heartbeat"]
  })

  tags = {
    Name        = "${var.project_name}-alertmanager-heartbeat"
    Environment = var.environment
    ManagedBy   = "terraform"
  }
}

resource "aws_cloudwatch_event_target" "alertmanager_heartbeat" {
  count = local.heartbeat_enabled ? 1 : 0

  rule      = aws_cloudwatch_event_rule.alertmanager_heartbeat[0].name
  target_id = "log"
  arn       = aws_cloudwatch_log_group.heartbeat[0].arn
}

resource "aws_cloudwatch_event_rule" "alertmanager_critical" {
  count = local.heartbeat_enabled ? 1 : 0

  name        = "${var.project_name}-alertmanager-critical"
  description = "울린 critical 알림"

  event_pattern = jsonencode({
    source        = [local.heartbeat_source]
    "detail-type" = ["critical"]
    detail        = { status = ["firing"] }
  })

  tags = {
    Name        = "${var.project_name}-alertmanager-critical"
    Environment = var.environment
    ManagedBy   = "terraform"
  }
}

# 문자는 알림 이름 · 요약 한 줄
resource "aws_cloudwatch_event_target" "alertmanager_critical" {
  count = local.heartbeat_enabled ? 1 : 0

  rule      = aws_cloudwatch_event_rule.alertmanager_critical[0].name
  target_id = "sms"
  arn       = aws_sns_topic.critical.arn

  input_transformer {
    input_paths = {
      name    = "$.detail.commonLabels.alertname"
      summary = "$.detail.commonAnnotations.summary"
    }
    input_template = "\"[${var.project_name}] <name> <summary>\""
  }
}

# 사이트 확인이 있었던 5분 구간만 값(구간 안 heartbeat 수, 없으면 0), 확인이 없는 시간은 상태 그대로
resource "aws_cloudwatch_metric_alarm" "heartbeat" {
  count = local.heartbeat_enabled ? 1 : 0

  alarm_name        = "${var.project_name}-alertmanager-heartbeat"
  alarm_description = "Alertmanager heartbeat 끊김(Prometheus · Alertmanager 멈춤이나 슬랙 전달 경로 장애)"

  metric_query {
    id          = "e1"
    expression  = "IF(m1 > 0, FILL(m2, 0))"
    label       = "heartbeat 수"
    return_data = true
  }

  metric_query {
    id = "m1"

    metric {
      namespace   = "AWS/Events"
      metric_name = "Invocations"
      dimensions  = { RuleName = local.heartbeat_gate_rule }
      stat        = "Sum"
      period      = 300
    }
  }

  metric_query {
    id = "m2"

    metric {
      namespace   = "AWS/Events"
      metric_name = "Invocations"
      dimensions  = { RuleName = aws_cloudwatch_event_rule.alertmanager_heartbeat[0].name }
      stat        = "Sum"
      period      = 300
    }
  }

  evaluation_periods  = 2
  datapoints_to_alarm = 2
  threshold           = 1
  comparison_operator = "LessThanThreshold"
  treat_missing_data  = "ignore"

  alarm_actions = [aws_sns_topic.alarms.arn, aws_sns_topic.critical.arn]

  tags = {
    Name        = "${var.project_name}-alertmanager-heartbeat"
    Environment = var.environment
    ManagedBy   = "terraform"
  }
}

# heartbeat 알람의 상태 변화 → 기존 슬랙 API Destination(클러스터 안 슬랙 경로와 따로)
resource "aws_cloudwatch_event_rule" "heartbeat_notice" {
  for_each = local.heartbeat_notices

  name        = "${var.project_name}-heartbeat-notice-${each.key}"
  description = "heartbeat 알람 ${join(" · ", each.value.state)}"

  event_pattern = jsonencode({
    source        = ["aws.cloudwatch"]
    "detail-type" = ["CloudWatch Alarm State Change"]
    detail = {
      alarmName     = [aws_cloudwatch_metric_alarm.heartbeat[0].alarm_name]
      state         = { value = each.value.state }
      previousState = { value = each.value.previous }
    }
  })

  tags = {
    Name        = "${var.project_name}-heartbeat-notice-${each.key}"
    Environment = var.environment
    ManagedBy   = "terraform"
  }
}

resource "aws_cloudwatch_event_target" "heartbeat_notice" {
  for_each = local.heartbeat_notices

  rule      = aws_cloudwatch_event_rule.heartbeat_notice[each.key].name
  target_id = "slack"
  arn       = aws_cloudwatch_event_api_destination.slack[0].arn
  role_arn  = aws_iam_role.ec2_stop_alert[0].arn
  input     = jsonencode({ text = each.value.text })
}
