# Monitoring Stack

Prometheus · Grafana · AlertManager · Loki · Alloy · Tempo, 자바 서비스는 OpenTelemetry Java Agent

- 배포 — ArgoCD 의 `prometheus` · `loki` · `alloy` · `tempo` Application([`argocd/apps`](../argocd/apps/values.yaml)), 값은 이 폴더의 `*-values.yaml`
- 운영 주소 — Grafana 하나(Cloudflare Access 뒤), Prometheus · AlertManager 는 클러스터 안
- 대응 문서 — [RUNBOOK.md](RUNBOOK.md)

<br>

## 알림

- 규칙 — `charts/ggeolmuse/templates/monitoring/rules/`(그룹마다 한 파일, `prometheusrule.yaml` 이 모음), 알림마다 대응 문서 · 대시보드 링크
- 테스트 — [`alert-rules-test/`](alert-rules-test/)(promtool, 규칙과 같은 그룹마다 한 파일), 대응 문서 · 대시보드 링크 · 울리는 테스트가 빠지면 CI 실패
- 로그 규칙 — [`loki-values.yaml`](loki-values.yaml), 서비스 ERROR 급증 · 화면 오류 급증을 Loki 가 직접 보고 AlertManager 로
- 받는 곳 — Slack(AlertmanagerConfig), critical 은 문자도
- 억제 — 원인 알림(노드 · 브로커 · 서비스 정지, 빠른 소진)이 울리는 동안 그 여파인 알림은 안 보냄, 규칙은 `alertmanagerconfig.yaml`
- 끈 차트 내장 알림 — 노드 정지 · 아침 기동 때 늘 울리는 것, 대신 30분 기준 노드 · 파드 준비 알림

<details>
<summary><b>그룹 · 확인 장치</b></summary>

<br>

| 그룹 | 알림 |
|---|---|
| service-availability | ServiceDown · RedisDown · KafkaBrokerDown · ServiceRestarting · CronJobStale |
| resource-usage | HighCpuUsage · HighMemoryUsage · CriticalMemoryUsage |
| backtest · chat | BacktestSlow · ChatLlmFailing · ChatLlmQuotaExhausted |
| slo | 가용성 · 지연 소진율(빠름 · 느림) |
| logs(Loki) | ServiceErrorLogs · BrowserErrorLogs |
| config-server | ConfigServerDown · ConfigServerHighLatency · ConfigServerUnauthorized |
| resilience | CircuitBreakerOpen · CircuitBreakerMissing · InternalCallRejected |
| trade-settlement | KafkaDeadLetter · KafkaConsumerLag · KafkaCollectionLag · TradeEventsUnpublished · TradeBuysPending · TradeSellsUnsettled · TradeCancelNeedsReview · TradeSplitNeedsReview · TradeSplitBackfillFailed · DeletionOverdue · AccountLedgerMismatch |
| market-data | CandleCollectionMissing · MarketDataTaskMissing |

- 아침 기동 확인 — 평일 07:20 CronJob `morning-check`, Ready · 공개 시세 · Watchdog 결과 한 줄을 Slack 으로
- 낮 동안 사이트 확인 — AWS 에서 5분마다 프론트 · 시세 · /auth([`uptime-check.tf`](../../terraform/ops/uptime-check.tf))
- 바깥 heartbeat — Watchdog 을 AWS 입구로([`heartbeat.tf`](../../terraform/ops/heartbeat.tf)), 끊기면 이메일 · 문자 · Slack
- 앱 지표 대조 — E2E 뒤 규칙이 읽는 지표 이름이 앱 출력에 있는지(`tools/cmd/app-metrics`)

</details>

<br>

## 로그 · 트레이스

- 로그 — Alloy(노드마다) → Loki(7일), 브라우저 오류는 frontend-web nginx 가 `client_error` JSON 한 줄로
- 트레이스 — OpenTelemetry Agent → Tempo(1일), 운영 샘플링 0.25, `/actuator` 제외
- 연결 — Grafana 에서 로그의 `trace_id` ↔ 트레이스

<br>

## 대시보드

차트의 `dashboards/` JSON 을 ArgoCD 가 ConfigMap 으로, Grafana sidecar 가 읽음

- `business-metrics.json` — 백테스트 실행 · 체결 수와 금액
- `ggeolmuse-services.json` — 서비스별 요청 · 5xx · 응답 시간 · DB 연결 풀 · Kafka · 오류 로그
- `jvm-micrometer.json` — JVM 메모리 · GC · 스레드 · CPU
- `resilience4j-metrics.json` — 서킷 · 재시도 · 벌크헤드 · 시간 초과 · 경로별 429
