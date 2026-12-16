{{- define "ggeolmuse.rules.chat" }}

    - name: chat
      interval: 30s
      rules:
        - alert: ChatLlmFailing
          # 10분 동안 OpenAI 호출 절반 넘게 실패(시간 초과 · 속도 제한 · 한도 소진 · 오류), 호출 5건 미만인 창은 빼고
          expr: |
            sum(increase(chat_llm_calls_total{job="chat-service", outcome!="ok"}[10m]))
            / sum(increase(chat_llm_calls_total{job="chat-service"}[10m]))
            > 0.5
            and sum(increase(chat_llm_calls_total{job="chat-service"}[10m])) >= 5
          for: 5m
          labels:
            severity: warning
            category: ai
          annotations:
            summary: "AI 대화 모델 호출 실패가 절반 넘음"
            description: '최근 10분 OpenAI 호출 실패 비율 {{ `{{ $value | humanizePercentage }}` }} · 5분 지속 · 결과별 수는 chat_llm_calls_total'
            {{- include "ggeolmuse.alertLinks" (list $ "ChatLlmFailing" "ggeolmuse-business") | nindent 12 }}

        - alert: ChatLlmQuotaExhausted
          # OpenAI 가 계정 한도 소진(insufficient_quota)으로 거절(예산을 올리거나 다음 달까지 AI 대화 전부 실패)
          expr: sum(increase(chat_llm_calls_total{job="chat-service", outcome="quota"}[10m])) > 0
          labels:
            severity: warning
            category: ai
          annotations:
            summary: "OpenAI 계정 한도 소진"
            description: '최근 10분 한도 소진 거절 {{ `{{ $value | printf "%.0f" }}` }}건 · OpenAI 대시보드의 예산 · 결제 확인'
            {{- include "ggeolmuse.alertLinks" (list $ "ChatLlmQuotaExhausted" "ggeolmuse-business") | nindent 12 }}
{{- end }}
