# Terraform(운영)

운영 AWS 자원. 클러스터(EC2 · 보안 그룹 · 노드 역할)는 상태를 따로 둔 [`../cluster`](../cluster)

- DB — RDS PostgreSQL(Single-AZ · 자동 백업 · 삭제 보호)
- 가동 시간 — EventBridge 스케줄러로 노드 · RDS 평일 시작 · 중지
- 알람 — 스케줄 실패 · 노드 상태 · RDS · 월 예산, 이메일과 Slack
- 사이트 확인 — 가동 시간에 5분마다, Alertmanager 가 멈추면 따로 알림
- 백업 — 월간 DB 덤프 버킷
- CI — 바꾸는 PR 과 master(주 1회)에서 읽기 전용 plan, master 에 차이가 있으면 실패
