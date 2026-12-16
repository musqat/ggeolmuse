{{- define "ggeolmuse.rules.backtest" }}

    # 백테스트 실행 시간
    - name: backtest
      interval: 30s
      rules:
        - alert: BacktestSlow
          # 종류별 10분 평균 실행 시간 10초 초과(게이트웨이 응답 제한 30초의 3분의 1), 실행이 없는 창은 값 없음
          expr: |
            sum by (kind) (rate(backtest_run_seconds_sum{job="backtest-service"}[10m]))
            / sum by (kind) (rate(backtest_run_seconds_count{job="backtest-service"}[10m]))
            > 10
          for: 5m
          labels:
            severity: warning
            category: backtest
          annotations:
            summary: "느린 백테스트: {{ `{{ $labels.kind }}` }}"
            description: '{{ `{{ $labels.kind }}` }} 백테스트 평균 {{ `{{ $value | printf "%.1f" }}` }}초 · 10분 창 · 5분 지속 · 게이트웨이 응답 제한 30초'
            {{- include "ggeolmuse.alertLinks" (list $ "BacktestSlow" "ggeolmuse-business") | nindent 12 }}
{{- end }}
