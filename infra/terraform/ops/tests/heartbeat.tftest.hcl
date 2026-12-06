# Alertmanager heartbeat · critical 문자(웹훅 입구 · 규칙 · 알람)를 가짜 AWS 프로바이더로 확인
mock_provider "aws" {
  mock_data "aws_caller_identity" {
    defaults = { account_id = "123456789012" }
  }
  mock_resource "aws_iam_role" {
    defaults = { arn = "arn:aws:iam::123456789012:role/mock" }
  }
  mock_resource "aws_sns_topic" {
    defaults = { arn = "arn:aws:sns:ap-northeast-2:123456789012:mock" }
  }
  mock_resource "aws_cloudwatch_event_connection" {
    defaults = { arn = "arn:aws:events:ap-northeast-2:123456789012:connection/mock/mock" }
  }
  mock_resource "aws_cloudwatch_event_api_destination" {
    defaults = { arn = "arn:aws:events:ap-northeast-2:123456789012:api-destination/mock/mock" }
  }
  mock_resource "aws_cloudwatch_log_group" {
    defaults = { arn = "arn:aws:logs:ap-northeast-2:123456789012:log-group:mock" }
  }
  mock_resource "aws_apigatewayv2_api" {
    defaults = { api_endpoint = "https://abc123.execute-api.ap-northeast-2.amazonaws.com" }
  }
}

# 이메일 · 문자 토픽 ARN(알람 대상 비교)
override_resource {
  target = aws_sns_topic.alarms
  values = { arn = "arn:aws:sns:ap-northeast-2:123456789012:ggeolmuse-alarms" }
}
override_resource {
  target = aws_sns_topic.critical
  values = { arn = "arn:aws:sns:ap-northeast-2:123456789012:ggeolmuse-critical" }
}

# imports.tf 의 자원마다 override_resource(가짜 프로바이더는 import 를 못 함)
override_resource {
  target = aws_db_instance.postgres
}
override_resource {
  target = aws_s3_bucket.tfstate
}
override_resource {
  target = aws_s3_bucket_versioning.tfstate
}
override_resource {
  target = aws_s3_bucket_server_side_encryption_configuration.tfstate
}
override_resource {
  target = aws_s3_bucket_public_access_block.tfstate
}

variables {
  scheduled_instances = {
    control-plane = "i-0aaaaaaaaaaaaaaa1"
    worker-a      = "i-0bbbbbbbbbbbbbbb2"
    worker-b      = "i-0ccccccccccccccc3"
  }
  slack_webhook_url          = "https://hooks.slack.com/services/T000/B000/XXXX"
  alertmanager_webhook_token = "0123456789abcdef0123456789abcdef"
}

run "webhook_routes_put_events" {
  command = plan

  assert {
    condition     = toset(keys(aws_apigatewayv2_route.alertmanager)) == toset(["heartbeat", "critical"])
    error_message = "heartbeat · critical 두 경로"
  }

  assert {
    condition     = aws_apigatewayv2_route.alertmanager["heartbeat"].route_key == "POST /0123456789abcdef0123456789abcdef/heartbeat"
    error_message = "경로는 토큰 아래 POST"
  }

  assert {
    condition = alltrue([
      for k, i in aws_apigatewayv2_integration.alertmanager :
      i.integration_subtype == "EventBridge-PutEvents" && i.request_parameters["DetailType"] == k &&
      i.request_parameters["Source"] == "ggeolmuse.alertmanager" && i.request_parameters["Detail"] == "$request.body"
    ])
    error_message = "웹훅 본문을 경로 이름의 이벤트로 그대로 넣음"
  }

  assert {
    condition = (
      aws_apigatewayv2_stage.alertmanager[0].default_route_settings[0].throttling_rate_limit == 1 &&
      aws_apigatewayv2_stage.alertmanager[0].default_route_settings[0].throttling_burst_limit == 5
    )
    error_message = "입구는 초당 1건 · 몰려도 5건까지"
  }
}

run "ingest_role_trusts_api_gateway_without_source_condition" {
  command = plan

  assert {
    condition     = jsondecode(aws_iam_role.alertmanager_ingest[0].assume_role_policy).Statement[0].Principal.Service == "apigateway.amazonaws.com"
    error_message = "입구 역할은 API Gateway 가 맡음"
  }

  assert {
    condition     = !can(jsondecode(aws_iam_role.alertmanager_ingest[0].assume_role_policy).Statement[0].Condition)
    error_message = "입구 역할 신뢰 정책에 출처 조건 없음(API Gateway 연동은 출처 계정 값을 보내지 않음)"
  }
}

run "heartbeat_alarm_only_checked_periods" {
  command = apply

  # 지우기 금지 운영 자원은 만들지 않음(정리 단계에서 막힘)
  plan_options {
    target = [
      aws_cloudwatch_metric_alarm.heartbeat,
    ]
  }

  assert {
    condition = toset([
      for q in aws_cloudwatch_metric_alarm.heartbeat[0].metric_query :
      "${q.id} ${q.metric[0].namespace} ${q.metric[0].metric_name} ${q.metric[0].dimensions.RuleName} ${q.metric[0].stat} ${q.metric[0].period}"
      if length(q.metric) > 0
      ]) == toset([
      "m1 AWS/Events Invocations ggeolmuse-uptime-check-auth Sum 300",
      "m2 AWS/Events Invocations ggeolmuse-alertmanager-heartbeat Sum 300",
    ])
    error_message = "사이트 확인 규칙 호출 수와 heartbeat 규칙 호출 수를 5분 합으로"
  }

  assert {
    condition     = [for q in aws_cloudwatch_metric_alarm.heartbeat[0].metric_query : q.expression if q.return_data == true] == ["IF(m1 > 0, FILL(m2, 0))"]
    error_message = "사이트 확인이 있었던 구간에만 heartbeat 수(없으면 0)가 값으로 나옴"
  }

  assert {
    condition = (
      aws_cloudwatch_metric_alarm.heartbeat[0].comparison_operator == "LessThanThreshold" &&
      aws_cloudwatch_metric_alarm.heartbeat[0].threshold == 1 &&
      aws_cloudwatch_metric_alarm.heartbeat[0].evaluation_periods == 2 &&
      aws_cloudwatch_metric_alarm.heartbeat[0].datapoints_to_alarm == 2 &&
      aws_cloudwatch_metric_alarm.heartbeat[0].treat_missing_data == "ignore"
    )
    error_message = "가동 시간에 10분 연속 heartbeat 가 없으면 알람"
  }

  assert {
    condition     = aws_cloudwatch_metric_alarm.heartbeat[0].alarm_actions == toset(["arn:aws:sns:ap-northeast-2:123456789012:ggeolmuse-alarms", "arn:aws:sns:ap-northeast-2:123456789012:ggeolmuse-critical"])
    error_message = "끊기면 이메일 · 문자 토픽으로"
  }
}

run "critical_goes_to_sms" {
  command = apply

  plan_options {
    target = [
      aws_cloudwatch_event_target.alertmanager_critical,
      aws_sns_topic_subscription.critical_sms,
    ]
  }

  variables {
    critical_sms_number = "+821012345678"
  }

  assert {
    condition = jsondecode(aws_cloudwatch_event_rule.alertmanager_critical[0].event_pattern) == {
      source        = ["ggeolmuse.alertmanager"]
      "detail-type" = ["critical"]
      detail        = { status = ["firing"] }
    }
    error_message = "울린 critical 만"
  }

  assert {
    condition     = aws_cloudwatch_event_target.alertmanager_critical[0].arn == "arn:aws:sns:ap-northeast-2:123456789012:ggeolmuse-critical"
    error_message = "critical 은 문자 토픽으로"
  }

  assert {
    condition     = aws_sns_topic_subscription.critical_sms[0].protocol == "sms"
    error_message = "번호가 있으면 문자 구독"
  }
}

run "no_sms_without_number" {
  command = plan

  assert {
    condition     = length(aws_sns_topic_subscription.critical_sms) == 0
    error_message = "번호가 없으면 구독 없음"
  }
}

run "nothing_without_token" {
  command = plan

  variables {
    alertmanager_webhook_token = ""
  }

  assert {
    condition     = length(aws_apigatewayv2_api.alertmanager) == 0 && length(aws_cloudwatch_metric_alarm.heartbeat) == 0
    error_message = "토큰이 없으면 입구 · 알람을 만들지 않음"
  }
}

run "rejects_short_token" {
  command = plan

  variables {
    alertmanager_webhook_token = "short"
  }

  expect_failures = [var.alertmanager_webhook_token]
}
