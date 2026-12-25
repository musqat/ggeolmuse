package main

import (
	"slices"
	"testing"
)

// 이름이 data 보다 뒤에 오는 ConfigMap 과 이름이 비슷한 ConfigMap
const render = `
apiVersion: v1
kind: ConfigMap
metadata:
  name: loki
data:
  config.yaml: |
    auth_enabled: false
---
apiVersion: v1
data:
  log-errors.yaml: |
    groups:
      - name: log-errors
        rules:
          - alert: ServiceErrorLogs
            expr: sum(count_over_time({app="a"}[10m])) > 1
          - alert: BrowserErrorLogs
kind: ConfigMap
metadata:
  name: loki-log-rules
---
kind: StatefulSet
spec:
  template:
    spec:
      containers:
        - name: loki
          image: docker.io/grafana/loki:3.7.11
`

func TestConfigFileIgnoresKeyOrder(t *testing.T) {
	rules, err := configFile([]byte(render), "loki-log-rules", "log-errors.yaml")
	if err != nil {
		t.Fatal(err)
	}
	if got := alertNames(rules); !slices.Equal(got, []string{"BrowserErrorLogs", "ServiceErrorLogs"}) {
		t.Fatalf("알림 이름 %v", got)
	}
	if _, err := configFile([]byte(render), "loki", "log-errors.yaml"); err == nil {
		t.Fatal("없는 파일인데 오류가 없음")
	}
}

func TestImageOfKeepsTag(t *testing.T) {
	if got, err := imageOf([]byte(render), "grafana/loki"); err != nil || got != "docker.io/grafana/loki:3.7.11" {
		t.Fatalf("%q %v", got, err)
	}
	if _, err := imageOf([]byte(render), "grafana/alloy"); err == nil {
		t.Fatal("없는 이미지인데 오류가 없음")
	}
}

func TestWithoutRunbookNeedsExactHeading(t *testing.T) {
	runbook := "### ServiceErrorLogs\r\n\r\n본문 BrowserErrorLogs\n\n### BrowserErrorLogsOld\n"
	if got := withoutRunbook([]string{"BrowserErrorLogs", "ServiceErrorLogs"}, runbook); !slices.Equal(got, []string{"BrowserErrorLogs"}) {
		t.Fatalf("%v", got)
	}
}
