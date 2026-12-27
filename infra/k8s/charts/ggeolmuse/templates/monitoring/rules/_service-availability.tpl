{{- define "ggeolmuse.rules.service-availability" }}
    # 서비스 가용성 알림
    - name: service-availability
      interval: 30s
      rules:
        - alert: ServiceDown
          # 서비스마다 응답하는 파드가 하나도 없음(수집 대상 자체가 사라진 때 포함)
          expr: |
            sum by (job) (up{job=~"(config-server|gateway-server|user-service|trade-service|market-data-service|backtest-service|chat-service)"}) == 0
            or absent(up{job="config-server"})
            or absent(up{job="gateway-server"})
            or absent(up{job="user-service"})
            or absent(up{job="trade-service"})
            or absent(up{job="market-data-service"})
            or absent(up{job="backtest-service"})
            or absent(up{job="chat-service"})
          # 아침 기동 동안은 안 울리게 15분
          for: 15m
          labels:
            severity: critical
            category: availability
          annotations:
            summary: "서비스 다운 감지: {{ `{{ $labels.job }}` }}"
            description: '{{ `{{ $labels.job }}` }} 응답하는 파드 없음 · 15분 지속'
            {{- include "ggeolmuse.alertLinks" (list $ "ServiceDown" "ggeolmuse-services") | nindent 12 }}

        - alert: RedisDown
          # exporter 가 본 Redis 응답 없음, exporter 가 없어 지표가 없는 때도 포함
          expr: max(redis_up{job="redis"} or vector(0)) < 1
          for: 10m
          labels:
            severity: critical
            category: availability
          annotations:
            summary: "Redis 응답 없음"
            description: 'redis_up 0 또는 지표 없음 · 10분 지속 · redis 파드 상태 · 메모리 한도 확인'
            {{- include "ggeolmuse.alertLinks" (list $ "RedisDown" "ggeolmuse-services") | nindent 12 }}

        - alert: KafkaBrokerDown
          # exporter 가 본 브로커 0, exporter 가 브로커에 못 붙어 지표가 없는 때도 포함
          expr: max(kafka_brokers{job="kafka-exporter"} or vector(0)) < 1
          for: 10m
          labels:
            severity: critical
            category: availability
          annotations:
            summary: "Kafka 브로커 없음"
            description: 'kafka-exporter 가 보는 브로커 0 또는 지표 없음 · 10분 지속 · kafka 파드 확인'
            {{- include "ggeolmuse.alertLinks" (list $ "KafkaBrokerDown" "ggeolmuse-services") | nindent 12 }}

        - alert: ServiceRestarting
          # 부팅 때 1회 재시작은 빼고 크래시 루프만
          expr: increase(kube_pod_container_status_restarts_total{namespace="default", pod=~"(config-server|gateway-server|user-service|trade-service|market-data-service|backtest-service|chat-service).*"}[15m]) > 2
          for: 5m
          labels:
            severity: warning
            category: availability
          annotations:
            summary: "Pod 재시작 감지: {{ `{{ $labels.pod }}` }}"
            description: '{{ `{{ $labels.pod }}` }} 재시작 3회 초과 · 최근 15분'
            {{- include "ggeolmuse.alertLinks" (list $ "ServiceRestarting" "ggeolmuse-services") | nindent 12 }}
            namespace: "{{ `{{ $labels.namespace }}` }}"
            container: "{{ `{{ $labels.container }}` }}"

        - alert: CronJobStale
          # 마지막 성공(한 번도 없으면 만든 때)이 주기보다 오래됨(월간 백업 35일, 평일 아침 확인은 주말 포함 4일)
          expr: |
            (time() - (kube_cronjob_status_last_successful_time{namespace="default", cronjob="db-backup"}
              or on(cronjob) kube_cronjob_created{namespace="default", cronjob="db-backup"}) > 35 * 86400)
            or
            (time() - (kube_cronjob_status_last_successful_time{namespace="default", cronjob="morning-check"}
              or on(cronjob) kube_cronjob_created{namespace="default", cronjob="morning-check"}) > 4 * 86400)
          for: 1h
          labels:
            severity: warning
            category: availability
          annotations:
            summary: "정기 작업 {{ `{{ $labels.cronjob }}` }} 이 오래 성공하지 못함"
            description: '마지막 성공(없으면 만든 때) 뒤 {{ `{{ $value | humanizeDuration }}` }}'
            {{- include "ggeolmuse.alertLinks" (list $ "CronJobStale" "ggeolmuse-services") | nindent 12 }}
{{- end }}
