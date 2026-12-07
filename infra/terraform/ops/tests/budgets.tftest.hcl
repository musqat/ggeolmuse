# 월 비용 예산 · 알림을 가짜 AWS 프로바이더로 확인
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

run "budget_alerts_actual_and_forecast" {
  command = plan

  variables {
    monthly_budget_usd = 60
    alarm_email        = "ops@example.com"
  }

  assert {
    condition     = aws_budgets_budget.monthly[0].limit_amount == "60" && aws_budgets_budget.monthly[0].time_unit == "MONTHLY"
    error_message = "월 예산이 변수 금액 · 월 단위가 아님"
  }
  assert {
    condition     = toset([for n in aws_budgets_budget.monthly[0].notification : "${n.notification_type}:${n.threshold}"]) == toset(["ACTUAL:80", "FORECASTED:100"])
    error_message = "실제 80% · 예측 100% 알림이 아님"
  }
  assert {
    condition     = alltrue([for n in aws_budgets_budget.monthly[0].notification : n.subscriber_email_addresses == toset(["ops@example.com"])])
    error_message = "알림이 알람 이메일로 가지 않음"
  }
}

run "no_budget_without_amount_or_email" {
  command = plan

  variables {
    monthly_budget_usd = 0
    alarm_email        = "ops@example.com"
  }

  assert {
    condition     = length(aws_budgets_budget.monthly) == 0
    error_message = "금액이 0 인데 예산을 만듦"
  }
}
