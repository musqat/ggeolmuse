{{- define "ggeolmuse.rules.slo" }}

    # 빠른 소진: 30일 예산 2% 를 1시간에 쓰는 속도(14.4배, 짧은 창은 빠른 해제용) · 느린 소진: 5% 를 6시간에 쓰는 속도(6배)
    # 요청 20건 미만인 창은 제외
    - name: slo
      interval: 30s
      rules:
        - alert: AvailabilityBurnFast
          expr: |
            slo:gateway_errors:ratio_rate1h > (14.4 * 0.005)
            and slo:gateway_errors:ratio_rate5m > (14.4 * 0.005)
            and slo:gateway_requests:increase1h >= 20
          for: 2m
          labels:
            severity: critical
            category: slo
          annotations:
            summary: "가용성 예산 빠른 소진"
            description: '게이트웨이 5xx 비율 1시간 {{ `{{ $value | humanizePercentage }}` }} · 5분 창도 넘음 · 예산(0.5%)을 14.4배 속도로 씀'
            {{- include "ggeolmuse.alertLinks" (list $ "AvailabilityBurnFast" "ggeolmuse-services") | nindent 12 }}

        - alert: AvailabilityBurnSlow
          expr: |
            slo:gateway_errors:ratio_rate6h > (6 * 0.005)
            and slo:gateway_errors:ratio_rate30m > (6 * 0.005)
            and slo:gateway_requests:increase6h >= 20
          for: 15m
          labels:
            severity: warning
            category: slo
          annotations:
            summary: "가용성 예산 소진"
            description: '게이트웨이 5xx 비율 6시간 {{ `{{ $value | humanizePercentage }}` }} · 30분 창도 넘음 · 예산(0.5%)을 6배 속도로 씀'
            {{- include "ggeolmuse.alertLinks" (list $ "AvailabilityBurnSlow" "ggeolmuse-services") | nindent 12 }}

        - alert: LatencyBurnFast
          expr: |
            slo:gateway_slow:ratio_rate1h > (14.4 * 0.05)
            and slo:gateway_slow:ratio_rate5m > (14.4 * 0.05)
            and slo:gateway_requests:increase1h >= 20
          for: 2m
          labels:
            severity: critical
            category: slo
          annotations:
            summary: "지연 예산 빠른 소진"
            description: '게이트웨이 1초 넘은 요청 1시간 {{ `{{ $value | humanizePercentage }}` }} · 5분 창도 넘음 · 예산(5%)을 14.4배 속도로 씀'
            {{- include "ggeolmuse.alertLinks" (list $ "LatencyBurnFast" "ggeolmuse-services") | nindent 12 }}

        - alert: LatencyBurnSlow
          expr: |
            slo:gateway_slow:ratio_rate6h > (6 * 0.05)
            and slo:gateway_slow:ratio_rate30m > (6 * 0.05)
            and slo:gateway_requests:increase6h >= 20
          for: 15m
          labels:
            severity: warning
            category: slo
          annotations:
            summary: "지연 예산 소진"
            description: '게이트웨이 1초 넘은 요청 6시간 {{ `{{ $value | humanizePercentage }}` }} · 30분 창도 넘음 · 예산(5%)을 6배 속도로 씀'
            {{- include "ggeolmuse.alertLinks" (list $ "LatencyBurnSlow" "ggeolmuse-services") | nindent 12 }}
{{- end }}
