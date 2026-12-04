package main

import (
	"strings"
	"testing"
)

// 워크로드(컨테이너 · initContainer 는 YAML 흐름 표기)
func doc(kind, name, containers, inits string) string {
	return "apiVersion: apps/v1\nkind: " + kind + "\nmetadata:\n  name: " + name + "\nspec:\n  template:\n    spec:\n      containers: " + containers +
		"\n      initContainers: " + inits + "\n---\n"
}

const (
	probe = "{tcpSocket: {port: 80}}"
	both  = "{name: app, readinessProbe: " + probe + ", livenessProbe: " + probe + "}"
)

func TestRun(t *testing.T) {
	cases := []struct {
		name  string
		input string
		code  int
		want  string
	}{
		{"두 검사 다 있음: 통과", doc("Deployment", "web", "["+both+"]", "[]"), 0, "ok    Deployment/web app"},
		{"readiness 없음: 실패", doc("Deployment", "web", "[{name: app, livenessProbe: "+probe+"}]", "[]"), 1,
			"FAIL  Deployment/web app · [readiness] 검사 없음"},
		{"둘 다 없는 StatefulSet: 실패", doc("StatefulSet", "zk", "[{name: zk}]", "[]"), 1,
			"FAIL  StatefulSet/zk zk · [readiness liveness] 검사 없음"},
		{"사이드카 컨테이너도 봄: 실패", doc("Deployment", "redis", "["+both+", {name: exporter}]", "[]"), 1,
			"FAIL  Deployment/redis exporter · [readiness liveness] 검사 없음"},
		{"한 번 도는 initContainer 는 안 봄: 통과", doc("Deployment", "web", "["+both+"]", "[{name: wait}]"), 0, "ok    Deployment/web app"},
		{"네이티브 사이드카는 봄: 실패", doc("Deployment", "web", "["+both+"]", "[{name: agent, restartPolicy: Always}]"), 1,
			"FAIL  Deployment/web agent"},
		{"Job 만 있음: 실패", "apiVersion: batch/v1\nkind: Job\nmetadata:\n  name: j\n", 1, "FAIL  Deployment · StatefulSet 을 찾지 못함"},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			var out strings.Builder
			code := run(strings.NewReader(c.input), &out)
			if code != c.code || !strings.Contains(out.String(), c.want) {
				t.Fatalf("종료 %d, 출력\n%s\n기대 종료 %d · %q", code, out.String(), c.code, c.want)
			}
		})
	}
}
