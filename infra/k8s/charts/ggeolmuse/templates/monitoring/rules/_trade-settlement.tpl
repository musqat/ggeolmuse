{{- define "ggeolmuse.rules.trade-settlement" }}

    # 체결 잔액 반영
    - name: trade-settlement
      interval: 30s
      rules:
        - alert: KafkaDeadLetter
          # 재시도로 못 살린 메시지가 <토픽>.DLT 로 감(처리 법은 infra/k8s/monitoring/README.md)
          expr: sum by (job) (increase(kafka_dlt_records_total{job=~"(user-service|trade-service|market-data-service|backtest-service)"}[10m])) > 0
          labels:
            severity: warning
            category: messaging
          annotations:
            summary: "DLT 로 간 메시지: {{ `{{ $labels.job }}` }}"
            description: '{{ `{{ $labels.job }}` }} 최근 10분 {{ `{{ $value | printf "%.0f" }}` }}건 · 로그 "DLT 로 보냄" 확인'
            {{- include "ggeolmuse.alertLinks" (list $ "KafkaDeadLetter" "ggeolmuse-business") | nindent 12 }}

        - alert: KafkaConsumerLag
          # 소비자 그룹이 안 읽은 레코드가 쌓임(브로커 쪽 값이라 소비자 파드가 없어도 보임, 종목 수집 토픽은 아래 규칙이 따로)
          expr: sum by (consumergroup, topic) (kafka_consumergroup_lag{job="kafka-exporter", topic!="market.asset.created"}) > 100
          for: 10m
          labels:
            severity: warning
            category: messaging
          annotations:
            summary: "소비자 지연: {{ `{{ $labels.consumergroup }}` }} {{ `{{ $labels.topic }}` }}"
            description: '{{ `{{ $labels.topic }}` }} 에 안 읽은 레코드 {{ `{{ $value | printf "%.0f" }}` }}건 · 10분 지속 · 그룹 이름 앞의 서비스 리스너 로그 · 처리 시간 확인'
            {{- include "ggeolmuse.alertLinks" (list $ "KafkaConsumerLag" "ggeolmuse-business") | nindent 12 }}

        - alert: KafkaCollectionLag
          # 1시간 넘게 2000건 위(종목 수집은 한 건씩 오래 처리해 한꺼번에 더하면 쌓이는 게 정상)
          expr: sum by (consumergroup, topic) (kafka_consumergroup_lag{job="kafka-exporter", topic="market.asset.created"}) > 2000
          for: 1h
          labels:
            severity: warning
            category: messaging
          annotations:
            summary: "종목 수집 지연: {{ `{{ $labels.consumergroup }}` }}"
            description: '종목 수집 대기 {{ `{{ $value | printf "%.0f" }}` }}건 · 1시간 지속 · 종목을 한꺼번에 더했는지, market-data 수집 로그 확인'
            {{- include "ggeolmuse.alertLinks" (list $ "KafkaCollectionLag" "ggeolmuse-business") | nindent 12 }}

        - alert: TradeEventsUnpublished
          # 커밋한 체결의 이벤트를 1분 넘게 못 보냄(그만큼 잔액 반영이 밀림)
          expr: max(trade_events_unpublished{job="trade-service"}) > 0
          for: 10m
          labels:
            severity: critical
            category: messaging
          annotations:
            summary: "못 보낸 체결 이벤트"
            description: '1분 넘게 못 보낸 체결 {{ `{{ $value | printf "%.0f" }}` }}건 · 10분 지속 · 카프카 상태 확인'
            {{- include "ggeolmuse.alertLinks" (list $ "TradeEventsUnpublished" "ggeolmuse-business") | nindent 12 }}

        - alert: TradeBuysPending
          # 5분 넘게 정산을 기다리는 매수(5분마다 다시 보내도 안 풀림)
          expr: max(trade_buys_pending{job="trade-service"}) > 0
          for: 10m
          labels:
            severity: warning
            category: messaging
          annotations:
            summary: "정산을 기다리는 매수"
            description: '5분 넘게 대기 중인 매수 {{ `{{ $value | printf "%.0f" }}` }}건 · 10분 지속 · user 체결 소비자와 trading.trade.completed.DLT · user.trade.settled.DLT 확인'
            {{- include "ggeolmuse.alertLinks" (list $ "TradeBuysPending" "ggeolmuse-business") | nindent 12 }}

        - alert: TradeSellsUnsettled
          # 5분 넘게 정산 확인이 없는 매도(5분마다 다시 보내도 안 풀림)
          expr: max(trade_sells_unsettled{job="trade-service"}) > 0
          for: 10m
          labels:
            severity: warning
            category: messaging
          annotations:
            summary: "정산 확인이 없는 매도"
            description: '5분 넘게 정산 확인이 없는 매도 {{ `{{ $value | printf "%.0f" }}` }}건 · 10분 지속 · user 체결 소비자와 trading.trade.completed.DLT · user.trade.settled.DLT 확인'
            {{- include "ggeolmuse.alertLinks" (list $ "TradeSellsUnsettled" "ggeolmuse-business") | nindent 12 }}

        - alert: TradeCancelNeedsReview
          # 취소한 체결을 자동으로 다 되돌리지 못함(보유보다 많이 판 경우)
          expr: sum by (reason) (increase(trade_cancel_review_total{job="trade-service"}[10m])) > 0
          labels:
            severity: warning
            category: messaging
          annotations:
            summary: "체결 취소 확인 필요: {{ `{{ $labels.reason }}` }}"
            description: 'trade-service 최근 10분 {{ `{{ $value | printf "%.0f" }}` }}건 · 로그에서 tradeId 확인 · 잔액 수동 확인'
            {{- include "ggeolmuse.alertLinks" (list $ "TradeCancelNeedsReview" "ggeolmuse-business") | nindent 12 }}

        - alert: TradeSplitNeedsReview
          # 분할 전후를 못 가리거나 수량이 보유량 칸을 넘어 맞추지 못한 체결(풀릴 때까지 평일 정오마다 다시 셈)
          expr: sum by (reason) (increase(trade_split_unresolved_total{job="trade-service"}[10m])) > 0
          labels:
            severity: warning
            category: messaging
          annotations:
            summary: "분할을 반영하지 못한 체결: {{ `{{ $labels.reason }}` }}"
            description: 'trade-service 최근 10분 {{ `{{ $value | printf "%.0f" }}` }}건 · 로그에서 tradeId · 체결가 확인'
            {{- include "ggeolmuse.alertLinks" (list $ "TradeSplitNeedsReview" "ggeolmuse-business") | nindent 12 }}

        - alert: TradeSplitBackfillFailed
          # 평일 정오 백필에서 실패한 종목 · 배당 몫 재계산 요청
          expr: sum by (kind) (increase(trade_split_backfill_failures_total{job="trade-service"}[10m])) > 0
          labels:
            severity: warning
            category: messaging
          annotations:
            summary: "지난 분할 백필 실패: {{ `{{ $labels.kind }}` }}"
            description: 'trade-service 최근 10분 {{ `{{ $value | printf "%.0f" }}` }}건 · 로그의 종목과 이유 확인'
            {{- include "ggeolmuse.alertLinks" (list $ "TradeSplitBackfillFailed" "ggeolmuse-business") | nindent 12 }}

        - alert: DeletionOverdue
          # 1시간 넘게 끝나지 않은 탈퇴 정리 · 계좌 삭제 이벤트(1분마다 다시 해도 안 풀림)
          expr: max by (target) (user_deletions_overdue{job="user-service"}) > 0
          for: 10m
          labels:
            severity: warning
            category: messaging
          annotations:
            summary: "끝나지 않은 삭제: {{ `{{ $labels.target }}` }}"
            description: '1시간 넘게 남은 삭제 {{ `{{ $value | printf "%.0f" }}` }}건 · 10분 지속 · user-service 의 "다음 정리에서 다시" · "다음 다시 보내기에서" 로그와 Keycloak · 카프카 상태 확인'
            {{- include "ggeolmuse.alertLinks" (list $ "DeletionOverdue" "ggeolmuse-business") | nindent 12 }}

        - alert: AccountLedgerMismatch
          # 하루 한 번 대조에서 잔액과 원장 합이 다른 계좌(다음 대조까지 값 유지)
          expr: max(account_ledger_mismatch_accounts{job="user-service"}) > 0
          labels:
            severity: warning
            category: messaging
          annotations:
            summary: "잔액과 원장 합이 다른 계좌"
            description: 'user-service 대조에서 {{ `{{ $value | printf "%.0f" }}` }}개 계좌 · 로그의 accountId 와 차이 확인'
            {{- include "ggeolmuse.alertLinks" (list $ "AccountLedgerMismatch" "ggeolmuse-business") | nindent 12 }}
{{- end }}
