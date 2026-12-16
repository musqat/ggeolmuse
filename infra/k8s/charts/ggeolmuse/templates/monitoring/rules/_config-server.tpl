{{- define "ggeolmuse.rules.config-server" }}

    - name: config-server
      interval: 30s
      rules:
        - alert: ConfigServerDown
          expr: up{job="config-server"} == 0
          for: 5m
          labels:
            severity: critical
            category: config
          annotations:
            summary: "Config Server 다운"
            description: 'config-server 응답 없음 · 5분 지속 · 나머지 서비스 설정 조회 불가'
            {{- include "ggeolmuse.alertLinks" (list $ "ConfigServerDown" "ggeolmuse-services") | nindent 12 }}

        - alert: ConfigServerHighLatency
          # 5초 구간을 넘은 요청 5% 초과 = P95 5초 초과(가장 큰 구간 5초)
          expr: |
            (
              1 - sum(rate(http_server_requests_seconds_bucket{job="config-server", le="5.0"}[5m]))
              / sum(rate(http_server_requests_seconds_count{job="config-server"}[5m]))
            ) > 0.05
          for: 5m
          labels:
            severity: warning
            category: config
          annotations:
            summary: "Config Server 응답 지연"
            description: 'config-server P95 응답 5초 초과 · 5분 지속 · 서비스 기동 지연'
            {{- include "ggeolmuse.alertLinks" (list $ "ConfigServerHighLatency" "ggeolmuse-services") | nindent 12 }}

        - alert: ConfigServerUnauthorized
          # 클라이언트와 config-server 의 비밀번호 불일치로 나는 401
          expr: sum(rate(http_server_requests_seconds_count{job="config-server", status="401"}[5m])) * 60 > 0
          for: 5m
          labels:
            severity: critical
            category: config
          annotations:
            summary: "Config Server 인증 실패"
            description: 'config-server 401 응답 · 5분 지속 · 분당 {{ `{{ $value | printf "%.0f" }}` }}회 · 클라이언트 비밀번호 불일치 의심'
            {{- include "ggeolmuse.alertLinks" (list $ "ConfigServerUnauthorized" "ggeolmuse-services") | nindent 12 }}
{{- end }}
