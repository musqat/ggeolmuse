{{- define "ggeolmuse.rules.resource-usage" }}

    # 리소스 사용량 알림
    - name: resource-usage
      interval: 30s
      rules:
        - alert: HighCpuUsage
          # 컨테이너 CPU 사용량 ÷ CPU 한도(한도 없는 컨테이너는 제외)
          expr: |
            (
              sum by (namespace, pod, container) (
                rate(container_cpu_usage_seconds_total{namespace="default", container=~"(config-server|gateway-server|user-service|trade-service|market-data-service|backtest-service|chat-service)"}[5m])
              )
              / sum by (namespace, pod, container) (
                kube_pod_container_resource_limits{namespace="default", resource="cpu", container=~"(config-server|gateway-server|user-service|trade-service|market-data-service|backtest-service|chat-service)"}
              )
              * 100
            ) > 80
          for: 5m
          labels:
            severity: warning
            category: resource
          annotations:
            summary: "높은 CPU 사용률: {{ `{{ $labels.container }}` }}"
            description: '{{ `{{ $labels.pod }}` }} CPU 한도의 80% 초과 · 5분 지속 · 현재 {{ `{{ $value | printf "%.1f" }}` }}%'
            {{- include "ggeolmuse.alertLinks" (list $ "HighCpuUsage" "ggeolmuse-jvm") | nindent 12 }}

        - alert: HighMemoryUsage
          # GC 뒤 남는 힙 ÷ 오래 사는 힙 영역 최대(used 는 수거 전 쓰레기 포함)
          expr: |
            (
              jvm_gc_live_data_size_bytes{job=~"(config-server|gateway-server|user-service|trade-service|market-data-service|backtest-service)"}
              / jvm_gc_max_data_size_bytes{job=~"(config-server|gateway-server|user-service|trade-service|market-data-service|backtest-service)"}
              * 100
            ) > 85
          for: 5m
          labels:
            severity: warning
            category: resource
          annotations:
            summary: "높은 메모리 사용률: {{ `{{ $labels.job }}` }}"
            description: '{{ `{{ $labels.job }}` }} 힙 사용률 85% 초과 · 5분 지속 · 현재 {{ `{{ $value | printf "%.1f" }}` }}%'
            {{- include "ggeolmuse.alertLinks" (list $ "HighMemoryUsage" "ggeolmuse-jvm") | nindent 12 }}
            instance: "{{ `{{ $labels.instance }}` }}"

        - alert: CriticalMemoryUsage
          expr: |
            (
              jvm_gc_live_data_size_bytes{job=~"(config-server|gateway-server|user-service|trade-service|market-data-service|backtest-service)"}
              / jvm_gc_max_data_size_bytes{job=~"(config-server|gateway-server|user-service|trade-service|market-data-service|backtest-service)"}
              * 100
            ) > 95
          for: 2m
          labels:
            severity: critical
            category: resource
          annotations:
            summary: "심각한 메모리 부족: {{ `{{ $labels.job }}` }}"
            description: '{{ `{{ $labels.job }}` }} 힙 사용률 95% 초과 · 2분 지속 · 현재 {{ `{{ $value | printf "%.1f" }}` }}% · OOM 임박'
            {{- include "ggeolmuse.alertLinks" (list $ "CriticalMemoryUsage" "ggeolmuse-jvm") | nindent 12 }}
            instance: "{{ `{{ $labels.instance }}` }}"
{{- end }}
