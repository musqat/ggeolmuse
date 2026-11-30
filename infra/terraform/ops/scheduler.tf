# EC2 평일 07:00 시작 · 19:00 중지(KST, EventBridge Scheduler 가 Lambda 없이 EC2 API 호출)

# 이름표로 찾은 k8s 노드(꺼진 노드 포함, 하나도 없거나 둘 이상이면 plan 이 멈춤)
data "aws_instance" "k8s_node" {
  for_each = length(var.scheduled_instances) > 0 ? toset([]) : toset(var.k8s_node_names)

  filter {
    name   = "tag:Name"
    values = ["${var.project_name}-k8s-${each.key}"]
  }
  filter {
    name   = "instance-state-name"
    values = ["pending", "running", "stopping", "stopped"]
  }
}

locals {
  # 평일 켜고 끄는 EC2(이름 → 인스턴스 id)
  scheduled_instances = length(var.scheduled_instances) > 0 ? var.scheduled_instances : {
    for name, node in data.aws_instance.k8s_node : name => node.id
  }
  ec2_instance_arns = [for id in values(local.scheduled_instances) : "arn:aws:ec2:${var.aws_region}:${data.aws_caller_identity.current.account_id}:instance/${id}"]
  # EC2 평일 시작 · 중지와 가동 확인 스케줄 상태
  ec2_schedule_state = coalesce(var.ec2_scheduler_enabled, var.scheduler_enabled) ? "ENABLED" : "DISABLED"
  ec2_start_cron     = "cron(${var.scheduler_start_minute} ${var.scheduler_start_hour} ? * ${var.scheduler_days} *)"
  ec2_stop_cron      = "cron(${var.scheduler_stop_minute} ${var.scheduler_stop_hour} ? * ${var.scheduler_days} *)"
}

# Scheduler가 EC2를 제어할 때 사용할 역할
resource "aws_iam_role" "ec2_scheduler" {
  name        = "${var.project_name}-ec2-scheduler-role"
  description = "Role for EventBridge Scheduler to start/stop EC2"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect = "Allow"
        Principal = {
          Service = "scheduler.amazonaws.com"
        }
        Action = "sts:AssumeRole"
        Condition = {
          StringEquals = {
            "aws:SourceAccount" = data.aws_caller_identity.current.account_id
          }
        }
      }
    ]
  })

  tags = {
    Name        = "${var.project_name}-ec2-scheduler-role"
    Environment = var.environment
    ManagedBy   = "terraform"
  }
}

# 대상 인스턴스에 한정한 최소 권한
resource "aws_iam_role_policy" "ec2_scheduler" {
  name = "${var.project_name}-ec2-scheduler-policy"
  role = aws_iam_role.ec2_scheduler.id

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect = "Allow"
        Action = [
          "ec2:StartInstances",
          "ec2:StopInstances"
        ]
        Resource = local.ec2_instance_arns
      }
    ]
  })
}

resource "aws_scheduler_schedule_group" "ec2_scheduler" {
  name = "${var.project_name}-ec2-scheduler"

  tags = {
    Name        = "${var.project_name}-ec2-scheduler"
    Environment = var.environment
    ManagedBy   = "terraform"
  }
}

# 노드마다 스케줄 하나(한 노드가 못 켜져도 나머지는 켜짐)
resource "aws_scheduler_schedule" "ec2_start" {
  for_each = local.scheduled_instances

  name       = "${var.project_name}-ec2-start-${each.key}"
  group_name = aws_scheduler_schedule_group.ec2_scheduler.name
  state      = local.ec2_schedule_state

  schedule_expression          = local.ec2_start_cron
  schedule_expression_timezone = var.scheduler_timezone

  flexible_time_window {
    mode = "OFF"
  }

  target {
    arn      = "arn:aws:scheduler:::aws-sdk:ec2:startInstances"
    role_arn = aws_iam_role.ec2_scheduler.arn

    input = jsonencode({
      InstanceIds = [each.value]
    })

    retry_policy {
      maximum_retry_attempts       = 3
      maximum_event_age_in_seconds = 300
    }
  }

  # 정책 다음에 스케줄(참조가 없어 terraform 이 순서를 모름)
  depends_on = [aws_iam_role_policy.ec2_scheduler]
}

# 노드마다 스케줄 하나(한 노드를 못 꺼도 나머지는 꺼짐)
resource "aws_scheduler_schedule" "ec2_stop" {
  for_each = local.scheduled_instances

  name       = "${var.project_name}-ec2-stop-${each.key}"
  group_name = aws_scheduler_schedule_group.ec2_scheduler.name
  state      = local.ec2_schedule_state

  schedule_expression          = local.ec2_stop_cron
  schedule_expression_timezone = var.scheduler_timezone

  flexible_time_window {
    mode = "OFF"
  }

  target {
    arn      = "arn:aws:scheduler:::aws-sdk:ec2:stopInstances"
    role_arn = aws_iam_role.ec2_scheduler.arn

    input = jsonencode({
      InstanceIds = [each.value]
    })

    retry_policy {
      maximum_retry_attempts       = 3
      maximum_event_age_in_seconds = 300
    }
  }

  # 정책 다음에 스케줄(참조가 없어 terraform 이 순서를 모름)
  depends_on = [aws_iam_role_policy.ec2_scheduler]
}
