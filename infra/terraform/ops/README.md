# Terraform(운영)

운영 AWS 자원, 상태는 S3, AWS 제공자 버전 고정

- 핵심 자원 — RDS PostgreSQL(Single-AZ · 자동 백업 · 삭제 보호) · 상태 버킷, `prevent_destroy`
- 가동 시간 — EventBridge 스케줄러로 노드 · RDS 평일 시작 · 중지
- 알람 — 스케줄 실패 · 노드 상태 · RDS CPU · 저장 공간 · 연결 수, SNS 이메일과 Slack
- 노드 이벤트 — 시작 · 중지 · 스팟 회수 예고를 Slack 으로
- 사이트 확인 — 가동 시간에 5분마다 프론트 · 시세 · /auth
- heartbeat — Alertmanager Watchdog 입구, 끊기면 이메일 · 문자 · Slack
- 백업 버킷 — 월간 DB 덤프, 버전 관리
- 예산 — 월 예산 실제 80% · 예측 100% 알람

k8s 클러스터(노드 · 보안 그룹 · 노드 역할)는 상태를 따로 둔 [`../cluster`](../cluster)

<br>

## 읽기 전용 plan

- 언제 — `infra/terraform/ops/` 를 바꾸는 PR, master 는 주 1회 · 직접 실행(Actions 의 terraform plan)
- 결과 — 바뀌는 주소만 잡 요약에(값 · 상태 잠금 없음), master 의 plan 에 차이가 있으면 실패
- 역할 — GitHub OIDC, 읽기 전용(`ci-plan-role.tf`)
- 변수 — 저장소 시크릿 `TERRAFORM_TFVARS`(변수를 더하면 같이 갱신)
- 테스트 — 문법 검사 · 가짜 AWS 프로바이더 테스트(`tests/*.tftest.hcl`)
