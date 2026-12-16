{{- define "ggeolmuse.rules.resilience" }}

    # 서킷브레이커
    - name: resilience
      interval: 30s
      rules:
        - alert: CircuitBreakerOpen
          expr: resilience4j_circuitbreaker_state{job=~"(gateway-server|user-service|trade-service|backtest-service)", state="open"} > 0
          for: 1m
          labels:
            severity: warning
            category: resilience
          annotations:
            summary: "서킷 OPEN: {{ `{{ $labels.job }}` }} → {{ `{{ $labels.name }}` }}"
            description: '{{ `{{ $labels.job }}` }} → {{ `{{ $labels.name }}` }} 서킷 OPEN · 1분 지속 · 대상 서비스 호출 차단 중'
            {{- include "ggeolmuse.alertLinks" (list $ "CircuitBreakerOpen" "ggeolmuse-resilience4j") | nindent 12 }}

        - alert: CircuitBreakerMissing
          # 기대하는 (서비스, 서킷 이름) 지표 없음 = 설정 이름과 @CircuitBreaker 이름 불일치, 콜드 부팅 동안 15분 유예
          expr: |
            absent(resilience4j_circuitbreaker_state{job="backtest-service", name="marketDataService"})
            or absent(resilience4j_circuitbreaker_state{job="trade-service", name="marketService"})
            or absent(resilience4j_circuitbreaker_state{job="trade-service", name="userService"})
            or absent(resilience4j_circuitbreaker_state{job="user-service", name="marketDataService"})
          for: 15m
          labels:
            severity: warning
            category: resilience
          annotations:
            summary: "서킷 메트릭 없음: {{ `{{ $labels.job }}` }} / {{ `{{ $labels.name }}` }}"
            description: '{{ `{{ $labels.job }}` }} 에 {{ `{{ $labels.name }}` }} 서킷 메트릭 없음 · 15분 지속 · 설정 instances 이름과 @CircuitBreaker 이름 불일치 의심'
            {{- include "ggeolmuse.alertLinks" (list $ "CircuitBreakerMissing" "ggeolmuse-resilience4j") | nindent 12 }}

        - alert: InternalCallRejected
          # 내부 경로가 서비스 토큰을 401 · 403 으로 거부(Keycloak 서비스 클라이언트의 service 역할 누락 · 경로별 호출자 목록 어긋남)
          expr: sum by (job) (increase(internal_call_rejected_total[5m])) > 0
          for: 5m
          labels:
            severity: critical
            category: resilience
          annotations:
            summary: "내부 호출 거부: {{ `{{ $labels.job }}` }}"
            description: '{{ `{{ $labels.job }}` }} 의 내부 호출이 401 · 403 으로 거부됨 · 5분 지속 · 5분에 {{ `{{ $value | printf "%.0f" }}` }}회 · Keycloak 서비스 클라이언트 역할 · 호출 쌍 확인'
            {{- include "ggeolmuse.alertLinks" (list $ "InternalCallRejected" "ggeolmuse-resilience4j") | nindent 12 }}
{{- end }}
