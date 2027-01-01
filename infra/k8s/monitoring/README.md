# 관측

Prometheus · Grafana · AlertManager · Loki · Alloy · Tempo, 자바 서비스는 OpenTelemetry Java Agent

- 배포 — ArgoCD, 값은 이 폴더의 `*-values.yaml`
- 접속 — Grafana 하나만 Cloudflare Access 뒤에, 나머지는 클러스터 안
- 로그 — Alloy → Loki(7일), 브라우저 오류도 함께
- 트레이스 — OpenTelemetry Agent → Tempo(1일), Grafana 에서 로그와 서로 연결

<br>

## 알림

- 대상 — 서비스 정지 · 자원 · SLO 소진율 · 서킷 · 체결 정산 · 시세 수집 · 오류 로그([알림별 대응](RUNBOOK.md))
- 받는 곳 — Slack, critical 은 문자도
- 억제 — 원인 알림이 울리는 동안 그 여파인 알림은 보내지 않음
- 테스트 — 알림마다 promtool 테스트와 대응 문서, 빠지면 CI 실패
- 클러스터 밖 — AWS 에서 5분마다 사이트 확인, 알림 경로가 끊기면 이메일 · 문자 · Slack

<br>

## 대시보드

| 대시보드 | 보는 것 |
|---|---|
| 업무 지표 | 백테스트 실행 · 체결 수와 금액 |
| 서비스 | 요청 · 5xx · 응답 시간 · DB 연결 풀 · Kafka · 오류 로그 |
| JVM | 메모리 · GC · 스레드 · CPU |
| Resilience4j | 서킷 · 재시도 · 벌크헤드 · 시간 초과 · 429 |
