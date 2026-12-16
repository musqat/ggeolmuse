{{- define "ggeolmuse.rules.slo-recording" }}

    # SLO: 게이트웨이 요청 가용성 99.5% · 95% 1초 안
    # 창별 5xx 비율 · 1초 넘은 비율(백테스트 · 채팅 제외) · 요청 수
    - name: slo-recording
      interval: 30s
      rules:
        {{- range list "5m" "30m" "1h" "6h" }}
        - record: slo:gateway_errors:ratio_rate{{ . }}
          expr: |
            sum(rate(spring_cloud_gateway_requests_seconds_count{job="gateway-server", httpStatusCode=~"5.."}[{{ . }}]))
            / sum(rate(spring_cloud_gateway_requests_seconds_count{job="gateway-server"}[{{ . }}]))
        - record: slo:gateway_slow:ratio_rate{{ . }}
          expr: |
            1 - (
              sum(rate(spring_cloud_gateway_requests_seconds_bucket{job="gateway-server", routeId!~"backtest-route|chat-route", le="1.0"}[{{ . }}]))
              / sum(rate(spring_cloud_gateway_requests_seconds_count{job="gateway-server", routeId!~"backtest-route|chat-route"}[{{ . }}]))
            )
        - record: slo:gateway_requests:increase{{ . }}
          expr: sum(increase(spring_cloud_gateway_requests_seconds_count{job="gateway-server"}[{{ . }}]))
        {{- end }}
{{- end }}
