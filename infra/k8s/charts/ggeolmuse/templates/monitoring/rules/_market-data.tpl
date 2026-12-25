{{- define "ggeolmuse.rules.market-data" }}
    # 시세 수집
    - name: market-data
      interval: 1m
      rules:
        - alert: CandleCollectionMissing
          # 평일 10시(KST)인데 오늘 7시 30분 캔들 수집의 완료가 없음(종목 절반 이상이 실패했거나 활성 종목의 20% 가 안 되는 수집은 완료가 아님, 다시 뜬 파드는 DB 의 완료 시각을 냄)
          expr: |
            max(marketdata_task_last_success_seconds{job="market-data-service", task="candles"})
              < floor((vector(time()) + 32400) / 86400) * 86400 - 5400
            and day_of_week(vector(time() + 32400)) > 0
            and day_of_week(vector(time() + 32400)) < 6
            and hour(vector(time() + 32400)) >= 10
          for: 10m
          labels:
            severity: warning
            category: collection
          annotations:
            summary: "오늘 캔들 갱신 없음"
            description: '평일 10시(KST)까지 오늘 7시 30분 캔들 수집이 끝나지 않았거나 종목 절반 이상이 실패 · market-data 로그의 "수집 완료" 줄 · Yahoo 응답 확인'
            {{- include "ggeolmuse.alertLinks" (list $ "CandleCollectionMissing" "ggeolmuse-business") | nindent 12 }}

        - alert: MarketDataTaskMissing
          # 평일 정한 시각까지 오늘 그 작업의 성공이 없음(환율 11:10 → 12시, 시가총액 10:00 → 11시, 신규 상장 08:00 → 9시, 다시 뜬 파드는 DB 의 성공 시각을 냄)
          expr: |
            (
              (
                max by (task) (marketdata_task_last_success_seconds{job="market-data-service", task="fx"}) < scalar(floor((vector(time()) + 32400) / 86400) * 86400) + 7800
                and on() hour(vector(time() + 32400)) >= 12
              )
              or
              (
                max by (task) (marketdata_task_last_success_seconds{job="market-data-service", task="market_cap"}) < scalar(floor((vector(time()) + 32400) / 86400) * 86400) + 3600
                and on() hour(vector(time() + 32400)) >= 11
              )
              or
              (
                max by (task) (marketdata_task_last_success_seconds{job="market-data-service", task="new_listing"}) < scalar(floor((vector(time()) + 32400) / 86400) * 86400) - 3600
                and on() hour(vector(time() + 32400)) >= 9
              )
            )
            and on() day_of_week(vector(time() + 32400)) > 0
            and on() day_of_week(vector(time() + 32400)) < 6
          for: 10m
          labels:
            severity: warning
            category: collection
          annotations:
            summary: "오늘 수집 작업 성공 없음: {{ `{{ $labels.task }}` }}"
            description: '평일 정한 시각까지 오늘 {{ `{{ $labels.task }}` }} 작업이 성공하지 않음 · market-data 로그의 그 작업 줄 · 외부 응답 확인'
            {{- include "ggeolmuse.alertLinks" (list $ "MarketDataTaskMissing" "ggeolmuse-business") | nindent 12 }}
{{- end }}
