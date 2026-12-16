{{/* 알림 하나의 대응 문서 · 대시보드 주소 두 줄(인자: 루트 · 알림 이름 · 대시보드 uid) */}}
{{- define "ggeolmuse.alertLinks" -}}
{{- $root := index . 0 -}}
runbook_url: "{{ $root.Values.monitoring.prometheusRule.runbookUrl }}#{{ index . 1 | lower }}"
dashboard_url: "{{ $root.Values.monitoring.prometheusRule.grafanaUrl }}/d/{{ index . 2 }}"
{{- end }}
