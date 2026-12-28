# 알림 대응

알림마다 뜻 · 볼 곳 · 할 일. 규칙은 `infra/k8s/charts/ggeolmuse/templates/monitoring/rules/`, 테스트는
[`alert-rules-test/`](alert-rules-test/), 알림 목록과 라우팅은 [README](README.md#알림) 에 있다. 슬랙 알림의
`runbook_url` 이 이 문서의 알림 이름 제목을 가리킨다.

로그는 리포의 `tools` 폴더에서 바로 읽는다. 줄 수만 볼 때는 `-count`, 찾을 말은 `-grep` 이다.

```bash
go run ./cmd/loki-query -app trade-service -level error -since 1h
```

## 서비스 가용성

### ServiceDown

7개 서비스 가운데 하나가 응답하는 파드 없이 15분 넘게 이어진다. 레플리카가 모두 `up` 0 이거나, 파드가 Pending · 없음이라
수집 대상 자체가 사라진 때다. 레플리카 하나만 빠진 것은 이 알림이 아니라 KubePodNotReady(30분)가 알린다. 아침 기동은 15분 안에 끝난다.

`Pending` 이면 노드 자원(`kubectl describe node` 의 요청 합), `CrashLoopBackOff` 면 직전 로그, `Running` 인데 0 이면
ServiceMonitor 가 고르는 관리 포트(9090)와 NetworkPolicy 를 본다.

### RedisDown

redis_exporter 가 본 `redis_up` 이 0 이거나 지표가 10분 넘게 없다. exporter 는 redis 파드 안의 컨테이너라 파드가
없어도 이 알림이 된다.

`OOMKilled` 면 `maxmemory`(256mb)와 컨테이너 메모리 한도를 같이 본다. 비밀번호가 바뀌었으면 exporter 로그에 인증
오류가 남는다. 이때는 시크릿 `ggeolmuse-secrets` 의 `REDIS_PASSWORD` 가 바뀐 뒤 redis 파드를 다시 띄운다.

### KafkaBrokerDown

kafka-exporter 가 본 브로커 수가 0 이거나 지표가 10분 넘게 없다. exporter 는 브로커에 붙지 못하면 다시 시작하므로
지표가 없는 쪽이 흔하다. 체결 이벤트 · 정산이 이 동안 밀린다.

파드가 `Init` 에서 멈췄으면 `format-storage` 컨테이너 로그에서 저장소 포맷 결과를 본다. 디스크(`kafka-data-kafka-0` PVC)가 찼으면 보관 시간
(`logRetentionHours`)을 줄인다.

### ServiceRestarting

한 파드가 최근 15분에 3번 넘게 재시작했고 5분 이어진다(크래시 루프). 부팅 때 한 번은 세지 않는다.

`OOMKilled` 면 힙 · 컨테이너 한도, 아니면 직전 로그의 예외를 본다.

### CronJobStale

정기 작업의 마지막 성공이 주기보다 오래됐고 1시간 이어진다. 한 번도 성공하지 못했으면 만든 때부터 센다. 월간 백업(db-backup)은 35일, 평일 아침 확인(morning-check)은 주말을 넣어 4일이
기준이다.

`kubectl get cronjob` 의 마지막 실행 · 정지 여부와 `kubectl get jobs` 의 실패 Job 로그를 본다. 백업이면 덤프 컨테이너가 덤프 목차를 못 읽어 멈췄는지
(`pg_restore -l` 실패), S3 올리기 권한이 바뀌었는지 본다. 고친 뒤 `kubectl create job --from=cronjob/<이름> <이름>-manual` 로 한 번 돌린다.

## 자원

### HighCpuUsage

컨테이너 CPU 사용량(cAdvisor `container_cpu_usage_seconds_total`)이 CPU 한도(kube-state-metrics
`kube_pod_container_resource_limits`)의 80% 를 5분 넘게 넘는다. 한도가 없는 컨테이너는 보지 않는다.
Grafana `ggeolmuse-services` 대시보드에서 같은 시간의 요청 수 · 느린 경로를 보고, 한 번 몰린 것이면 두고 늘 높으면 한도를 올린다.

### HighMemoryUsage

GC 뒤 남는 힙(`jvm_gc_live_data_size_bytes`)이 오래 사는 힙 영역 최대(`jvm_gc_max_data_size_bytes`)의 85% 를
5분 넘게 넘는다. `used` 는 수거 전 쓰레기를 포함해 이 값을 쓴다. 계속 오르면 누수, 계단처럼 오르고 머물면 캐시 크기를 본다.

### CriticalMemoryUsage

같은 값이 95% 를 2분 넘게 넘는다. OOM 직전이다. JVM 대시보드에서 힙이 오르기 시작한 때와 그때 몰린 요청을 보고,
요청 탓이 아니면 서비스 값의 `xmx`(힙 최대)와 컨테이너 메모리 한도를 같이 올린다.

## 백테스트

### BacktestSlow

백테스트 종류별 10분 평균 실행 시간(`backtest_run_seconds`)이 10초 넘게 5분 이어진다. 게이트웨이 응답 제한 30초의
3분의 1 이다. 그 10분 동안 실행이 없으면 값이 없어 울리지 않는다. 시세 조회(market-data 응답 시간)와 백테스트 CPU
한도를 본다.

## AI 대화

### ChatLlmFailing

chat-service 의 OpenAI 호출이 10분 동안 절반 넘게 실패하고 5분 이어진다(호출 5건 미만인 창은 울리지 않음).
`chat_llm_calls_total` 의 `outcome` 으로 종류를 가른다. `timeout` 이 많으면 OpenAI 응답 지연(상태 페이지)과 호출 시간
제한(`answer_timeout_seconds` · `router_timeout_seconds`), `rate_limited` 면 분당 요청 · 토큰 한도, `error` 면 chat 로그의
`error.type` 을 본다. 로그 줄의 `trace_id` 로 그 요청의 트레이스를 연다.

### ChatLlmQuotaExhausted

OpenAI 가 계정 한도 소진(`insufficient_quota`)으로 호출을 거절했다. 이 상태가 풀릴 때까지 AI 대화 · 추천이 모두 503 이다.
OpenAI 대시보드의 월 예산 · 결제 수단을 확인하고, 예산을 올리지 않을 거면 공지로 알린다.

## 로그

규칙은 [`loki-values.yaml`](loki-values.yaml) 에 있고 Loki 가 직접 본다. 앱 지표가 멀쩡해도 로그에만 남는 실패를 잡는다.

### ServiceErrorLogs

서비스 하나가 10분 동안 ERROR 로그를 50줄 넘게 남기고 10분 이어진다. Grafana Explore 에서
`{namespace="default", app="<서비스>"} |~ "\"level\": ?\"ERROR\""` 로 줄을 보고, `logger` · `message` 로 묶어 많은 것부터
본다. 줄의 `trace_id` 로 그 요청의 트레이스를 연다. Kafka · DB · Redis 연결 오류가 여러 서비스에서 같이 늘었으면 그쪽
파드부터 본다. 늘 나는 줄이면 로그 수준을 낮춘다.

### BrowserErrorLogs

화면 오류 신고가 10분 동안 30건을 넘고 10분 이어진다. 한 사람이 같은 오류를 되풀이해도 늘어난다.
`{namespace="default", app="frontend-web"} |= "client_error"` 로 오류 문구와 브라우저를 보고, 방금 나간 화면이면 이전
이미지로 되돌린다.

## SLO

게이트웨이 경로 지표(`spring_cloud_gateway_requests_seconds`)로 가용성 99.5%(5xx 아닌 응답)와 요청의 95% 1초 안
(백테스트 · 채팅 경로 제외)을 본다. 요청이 20건 미만인 창은 보지 않는다. 1초 구간은 설정 리포 `gateway-server.yml` 에 있다.

### AvailabilityBurnFast

1시간 · 5분 창 모두 5xx 비율이 예산(0.5%)의 14.4배를 넘는다. 이 속도면 30일 예산의 2% 를 1시간에 쓴다.
Grafana `ggeolmuse-services` 대시보드에서 5xx 가 몰린 경로(`routeId`)를 찾고 그 서비스 로그를 본다.

### AvailabilityBurnSlow

6시간 · 30분 창 모두 6배를 넘는다. 빠른 소진보다 덜 급하다. 같은 순서로 본다.

### LatencyBurnFast

1시간 · 5분 창 모두 1초 넘은 요청 비율이 예산(5%)의 14.4배를 넘는다. 느린 경로와 그 서비스의 DB · 외부 호출
시간(트레이스)을 본다.

### LatencyBurnSlow

6시간 · 30분 창 모두 6배를 넘는다.

## config-server

### ConfigServerDown

config-server 가 5분 넘게 응답하지 않는다. 떠 있는 서비스는 받아 둔 설정으로 돌지만 새로 뜨는 파드는 설정을
못 받는다. ServiceDown 과 같은 순서로 본다.

### ConfigServerHighLatency

5초 구간을 넘은 요청이 5% 넘게 5분 이어진다(P95 5초 초과). 가장 큰 구간이 5초라 분위수 식으로는 5초를 넘는 값이
나오지 않는다. 설정 리포(GitHub) 응답과 config-server 로그의 clone · fetch 시간을 본다.

### ConfigServerUnauthorized

config-server 401 이 5분 넘게 이어진다. 클라이언트와 config-server 의 비밀번호가 다른 경우다. Secrets Manager
`ggeolmuse/production` 값과 ExternalSecret 동기화(`kubectl get externalsecret`) 시각을 보고, 바뀐 뒤 띄우지 않은
파드를 다시 띄운다.

## 서킷브레이커

### CircuitBreakerOpen

서킷이 1분 넘게 OPEN 이다. 대상 서비스 호출을 막는 중이다. 알림의 `name` 이 대상이므로 그 서비스의 ServiceDown ·
지연을 본다. 대상이 돌아오면 반열림 상태의 호출이 성공한 뒤 저절로 닫힌다.

### CircuitBreakerMissing

기대하는 (서비스, 서킷 이름) 지표가 15분 넘게 없다. 설정 리포의 `resilience4j.circuitbreaker.instances` 이름과
코드의 `@CircuitBreaker(name = ...)` 가 다를 때다. 둘을 맞춘다.

### InternalCallRejected

서비스가 다른 서비스의 내부 경로(`/api/internal/**`)를 부르다 401 · 403 으로 5분 넘게 거부당한다(`internal_call_rejected_total`).
대부분 Keycloak 서비스 클라이언트(`ggeolmuse-service-*`)의 Service accounts roles 에 realm 역할 `service` 가 없을 때다. 알림의 `job` 이
부르는 쪽이니 그 클라이언트의 역할을 확인하고, 넣었으면 그 서비스를 다시 띄워 새 토큰을 받게 한다. 역할이 있으면 받는 쪽
`SecurityConfig` 의 경로별 호출자 목록을 본다(호출 쌍 NetworkPolicy 에 막히면 403 이 아니라 연결 시간 초과다).

## 체결 잔액 반영

### KafkaDeadLetter

user · trade · market-data · backtest 가 재시도로 못 살린 메시지를 `<토픽>.DLT` 로 넘겼다(`kafka_dlt_records_total`). 원인은
그 서비스 로그의 `DLT 로 보냄` 줄과 DLT 메시지 헤더 `kafka_dlt-exception-message` 에 있다. 원인을 고친 뒤
DLT 메시지 값을 원래 토픽에 같은 키로 다시 넣는다(아래 명령). 키는 userId, `trading.dividend.reconcile` 은 accountId,
`market.asset.created` 는 종목 코드다.

- `trading.trade.completed` 는 user-service 가 처리한 체결을 `trade_settlements` 에 남겨 다시 넣어도 한 번만 반영하고, 남긴 결과를 다시 알린다
- `user.trade.settled` 는 trade-service 가 대기 매수만 완료로 바꿔 다시 넣어도 한 번만 반영한다
- `trading.dividend.reconcile` 은 처리 시점의 거래로 다시 계산해 몇 번 넣어도 같다
- `market.asset.created` 는 메시지의 종목을 다시 받아 있는 봉에 합쳐 몇 번 넣어도 같다
- `user.deleted` 는 그 사용자의 기록을 지우는 것이라 몇 번 넣어도 같다
- `trading.dividend.payout` 은 다시 넣지 않고 백필(관리자 시장 화면의 배당 몫 전체 재계산, `POST /api/admin/trade/dividends/reconcile`)을 돌린다. 지금 몫을 다 다시 보내 옛 메시지 값으로 돌아가지 않는다. 화면은 `GET /api/admin/trade/dividends/payout-diff` 가 빌 때까지(최대 30초) 다시 조회해 결과를 보인다

다른 토픽은 다시 넣기 전에 이미 반영됐는지 확인한다. 화면 계정은 쓰기 권한이 없어 kafka 파드에서 브로커 설정의 admin 계정으로 넣는다.

```bash
kubectl exec -it kafka-0 -n default -c kafka -- bash
umask 077
export KAFKA_HEAP_OPTS=-Xmx128m
{ printf 'security.protocol=SASL_PLAINTEXT\nsasl.mechanism=SCRAM-SHA-512\n'
  sed -n 's/^listener.name.internal.scram-sha-512.sasl.jaas.config=/sasl.jaas.config=/p' /run/kafka/server.properties
} > /tmp/admin.properties
cd /opt/kafka/bin
# 키와 값 보기
./kafka-console-consumer.sh --bootstrap-server kafka:9092 --command-config /tmp/admin.properties \
  --topic <토픽>.DLT --from-beginning --timeout-ms 10000 --formatter-property print.key=true --formatter-property key.separator='|'
# 위에서 고른 줄을 그대로 붙여 넣고 Ctrl+D
./kafka-console-producer.sh --bootstrap-server kafka:9092 --command-config /tmp/admin.properties \
  --topic <토픽> --reader-property parse.key=true --reader-property key.separator='|'
rm /tmp/admin.properties
```

### KafkaConsumerLag

소비자 그룹 · 토픽별 안 읽은 레코드(kafka-exporter 의 `kafka_consumergroup_lag` 합)가 100건 넘게 10분 이어진다. 브로커 쪽 값이라 소비자 파드가 없어도 보이고, 그룹 이름 앞부분이 서비스 이름이다. 종목 수집 토픽은
아래 알림이 따로 본다. 소비자 서비스의 리스너 로그와 처리 시간, 같은 그룹의 소비자 수(kafka-ui)를 본다.

### KafkaCollectionLag

종목 수집 토픽 `market.asset.created` 가 2000건 넘게
1시간 이어진다. 종목 수집은 한 건씩 오래 처리해 종목을 한꺼번에 더하면 쌓이는 게 정상이다. 한꺼번에 더한 일이 없으면
market-data 수집 로그의 `수집 진행` 줄이 늘고 있는지 본다. 기준은 지표가 나온 뒤 실제 값을 보고 다시 잡는다.

### TradeEventsUnpublished

trade-service 가 커밋한 체결 가운데 이벤트를 1분 넘게 못 보낸 수가 10분 넘게 0 보다 크다. 스케줄러가 30초마다 다시
보내므로 카프카가 돌아오면 0 으로 내려간다. KafkaBrokerDown 이 같이 왔는지 본다.

### TradeBuysPending

5분 넘게 정산을 기다리는 매수가 10분 넘게 남는다. 매수는 user-service 가 잔액을 뺀 뒤 보낸 정산됨을 받아야 보유에
들어간다. 스케줄러가 발행한 지 5분 넘은 대기 매수의 체결 이벤트를 다시 보내고, user-service 는 이미 처리한 체결이면
남긴 결과를 다시 알리므로 대개 저절로 풀린다.

10분 넘게 남으면 user-service 의 체결 소비자와 `trading.trade.completed.DLT` · `user.trade.settled.DLT` 를 본다.
user-service 가 정산됨을 보내기 전 버전이면 다시 보내도 결과를 알리지 않아 풀리지 않는다. user-service 를 올리면 다음
다시 보내기에 풀린다. 올릴 수 없으면 그 체결 ID 로 `trade_settlements` 를 보고, APPLIED 면 `tradeId` · `userId` ·
`accountId` 를 담은 값을 `user.trade.settled` 에, REJECTED 면 저장된 사유 코드를 담아 `user.trade.rejected` 에 키
userId 로 넣는다. 기록이 없으면 user-service 가 아직 그 체결을 처리하지 못한 것이라 위의 소비자 · DLT 쪽을 본다.

### TradeSellsUnsettled

5분 넘게 정산 확인이 없는 완료 매도가 10분 넘게 남는다. 매도는 저장할 때 보유를 줄이고, user-service 가 달러를 넣은
뒤 보낸 정산됨을 받아 정산 확인 시각을 남긴다. 스케줄러가 발행한 지 5분 넘은 매도 가운데 그 시각이 없는 것을 다시
보내고, user-service 는 체결마다 한 번만 반영하므로 달러가 두 번 들어가지 않는다.

10분 넘게 남으면 TradeBuysPending 과 같이 user-service 의 체결 소비자와 `trading.trade.completed.DLT` ·
`user.trade.settled.DLT` 를 본다. `trade_settlements` 가 REJECTED 면 매도가 취소되며 숫자에서 빠진다.

### TradeCancelNeedsReview

반영 실패로 체결을 취소했는데 자동으로 다 되돌리지 못했다. `uncovered_sell` 은 취소된 매수로 산 주식을 반영 실패가
오기 전에 판 경우로, 보유를 0 으로 두었다. 로그에서 tradeId 를 찾아 사용자 잔액을 손으로 맞춘다. 매수가 정산 뒤에
보유에 들어가면서 정산 전 주식은 팔 수 없어, 이 경우는 매수를 대기로 저장하기 전 버전으로 저장된 체결에서만 남는다.
배당은 경보 대상이 아니다. 취소하면 취소된 체결의 계좌 · 종목 배당 몫을 다시 계산해 이미 넣은 배당을 돌려받는다.

### TradeSplitNeedsReview

주식 분할을 반영하지 못한 체결이 있다. 맞추지 못한 체결은 수량 · 체결가가 분할 전 기준으로 남아
보유와 수익이 어긋난다. 평일 정오 백필이 다시 판정하므로 풀릴 때까지 평일마다 온다.

| reason | 뜻 | 볼 것 |
|---|---|---|
| no_price | 체결일 시세가 없어 그 종목의 분할 반영을 멈춤 | market-data 의 그 종목 일봉에 체결일이 있는지 |
| ambiguous | 체결가가 분할 전 · 후 어느 쪽에도 안 맞거나 양쪽에 다 맞음 | 체결일 저가 · 고가 · 수정 종가와 체결가, 분할 비율 |
| overflow | 반영하면 그 계좌의 수량이 보유량 칸(999,999,999.999999주)을 넘음 | 로그의 accountId 와 그 계좌의 보유 수량 |

trade-service 로그의 `분할 반영을 멈춤` · `분할 전후를 가리지 못해` 줄에서 tradeId · 종목 · 체결가를, `보유량 칸을 넘어 맞추지 않음` 줄에서 accountId 를 본다. 시세를 채웠으면
`POST /api/admin/trade/splits/backfill` 로 다시 돌린다. 비율이 1 에 가까운 분할은 양쪽 가격 범위가 겹쳐 시세를 채워도
풀리지 않는다.

### TradeSplitBackfillFailed

지난 분할 백필(평일 정오)에서 실패가 났다. `symbol` 은 분할 목록이나 시세를 받지 못했거나 반영하지 못한 종목이고,
`reconcile` 은 분할은 반영했는데 배당 몫 재계산 요청을 보내지 못한 자리다.

trade-service 로그에서 `symbol` 은 `지난 분할 백필 실패` 줄, `reconcile` 은 `배당 몫 재계산 요청 실패` 줄을 본다.
market-data 와 카프카가 살아 있으면 `POST /api/admin/trade/splits/backfill` 로 다시 돌린다. 이미 맞춘 체결은 다시 바뀌지
않는다.

### DeletionOverdue

지운 지 1시간 넘었는데 뒷정리가 끝나지 않은 기록이 10분 넘게 남는다(`user_deletions_overdue{target}`). user-service 가 1분마다
다시 하므로 원인이 풀리면 0 으로 내려간다. 남은 동안 `user` 는 Keycloak 계정이나 trade · backtest 의 기록이, `account` 는 trade 의
그 계좌 거래 · 보유가 지워지지 않은 상태다.

- `user` — `user_deletions` 에서 비어 있는 칸이 남은 단계다. `keycloak_deleted_at` 이면 `Keycloak 계정 삭제 실패` 로그의 오류를 보고, 401 · 403 이면 관리 클라이언트의 시크릿과 `manage-users` 역할을 확인한다. `event_published_at` 이면 `사용자 삭제 발행 실패` 로그와 KafkaBrokerDown 을 본다
- `account` — `계좌 삭제 발행 실패` 로그와 KafkaBrokerDown 을 본다

### AccountLedgerMismatch

하루 한 번 대조에서 잔액이 원장 시작 잔액 + 계좌 내역 변화 합과 다른 계좌가 있다. 내역 없이 잔액을 바꾼 경로가
생겼거나 손으로 잔액을 고친 경우다. 값은 다음 대조(하루 뒤, 재시작하면 10분 뒤)까지 남는다.

user-service 로그에서 `잔액과 원장 합이 다름` 줄의 accountId · 원화 차이 · 달러 차이를 본다. 그 계좌의
`account_history` 를 created_at 순으로 보고 차이와 같은 금액이 빠진 거래를 찾는다. 잔액을 고친 것이 맞으면 차이만큼
`account.ledger_opening_krw` · `ledger_opening_usd` 를 맞춘다.

## 시세 수집

### MarketDataTaskMissing

평일 정한 시각까지 그날 수집 작업의 성공 기록이 없다. market-data 가 작업마다 마지막 성공 시각을 `task_success` 테이블과
`marketdata_task_last_success_seconds{task}` 에 남기고, 다시 뜬 파드는 테이블 값을 읽어 같은 시각을 낸다.

| task | 작업 | 도는 시각 | 보는 시각 | 성공 |
|---|---|---|---|---|
| fx | 환율 | 11:10 · 15:00 | 12시 | 오늘(영업일 보정) 환율을 저장함 |
| market_cap | 시가총액 | 10:00 | 11시 | 넘긴 종목의 30% 이상 갱신함(관리자 전체 갱신 포함) |
| new_listing | 신규 상장 확인 | 08:00 | 9시 | 상장 목록을 받아 처리함(신규 없음 포함) |

신규 상장은 종목 수집을 켰을 때만 지표가 있다.
market-data 로그의 `[YF 스케줄러]` · `[YF-신규종목]` 줄에서 실패 이유(외부 응답 · 빈 목록)를 본다.
시가총액은 SEC 공시의 발행 주식 수 × 저장된 최근 종가다. `[SEC]` 줄의 회사 · 티커 수가 0 이거나 `설정 없음` 이면
config 리포의 `marketdata.sec.user-agent`(연락처가 든 User-Agent)를 본다. 갱신 비율은 `marketdata_market_cap_coverage`,
건너뛴 종목 수는 `marketdata_market_cap_skipped`. 저장된 값의 10배 넘게
오른 종목은 `저장된 값의 10배 넘게 올라 건너뜀` 줄에 남고 저장하지 않는다. 오른 값이 맞으면 관리자 종목 목록에서 그 종목만 갱신한다.

### CandleCollectionMissing

평일 10시(KST)인데 그날 7시 30분 캔들 수집의 완료 기록이 없다. market-data 가 1분 동안 처리한 종목 수가 그대로면 끝난 것으로
보고, 종목 수가 활성 종목의 20% 이상이고 절반 이상이 실패 · 빈값이 아니면 그 시각을 캔들 작업의 성공으로 남긴다(`task="candles"`, 위 MarketDataTaskMissing 과 같은 테이블 · 지표).
절반 이상이 실패 · 빈값이면 로그에 `완료로 보지 않음` 경고를 남긴다. 신규 상장 · 관리자 재수집처럼 몇 종목만 받은 수집은 성공으로 남기지 않는다. Yahoo 의 404 밖 HTTP 오류 · 연결 실패 · JSON 아닌 차단 화면은 그 종목의 실패로 센다(404 는 빈값).

7시 30분을 지나 뜬 날은 뜨자마자 한 번 돌린다(로그 `캔들 업데이트 시각을 지나`).
market-data 로그에 `캔들 업데이트 시작` 이 없으면 스케줄러(ShedLock 잠금 · 초기 수집 진행 중), `캔들 이벤트 발행이 연달아 3번 실패해 멈춤` 이면 Kafka 브로커, `수집 진행` 에서 멈췄으면 Yahoo 응답
(로그의 `HTTP오류` · `연결실패` 수)과 KafkaCollectionLag 를 본다. 다시 받으려면 관리자 토큰으로 `POST /api/admin/market/batch/candles` 를 부른다.
