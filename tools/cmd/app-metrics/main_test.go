package main

import (
	"slices"
	"testing"
)

const rules = `
groups:
  - name: app
    rules:
      - alert: GatewayErrors
        expr: sum(rate(spring_cloud_gateway_requests_seconds_count{job="gateway-server", httpStatusCode=~"5.."}[5m])) > 1
      - alert: GcPressure
        expr: jvm_gc_live_data_size_bytes{job=~"(user-service|trade-service)"} / jvm_gc_max_data_size_bytes{job=~"(user-service|trade-service)"} > 0.9
      - alert: ServiceDown
        expr: up{job="user-service"} == 0
      - alert: KafkaBrokerDown
        expr: kafka_brokers{job="kafka-exporter"} < 1
      - record: slo:errors:ratio_rate5m
        expr: sum(rate(http_server_requests_seconds_count{status=~"5.."}[5m]))
`

var outputs = map[string]string{
	"gateway-server": `# HELP spring_cloud_gateway_requests_seconds
# TYPE spring_cloud_gateway_requests_seconds histogram
spring_cloud_gateway_requests_seconds_count{httpMethod="GET",httpStatusCode="200",outcome="SUCCESSFUL",routeId="trade-route",routeUri="lb://trade-service",status="OK"} 3
`,
	"user-service": `jvm_gc_live_data_size_bytes{application="user-service"} 1.2E7
jvm_gc_max_data_size_bytes{application="user-service"} 2.6E8
`,
	"trade-service": `jvm_gc_max_data_size_bytes{application="trade-service"} 2.6E8
`,
}

func TestProblems(t *testing.T) {
	cases := []struct {
		name    string
		outputs map[string]string
		want    []string
		checked int
	}{
		{
			"앱 job 의 지표 이름 · 레이블이 출력에 있으면 통과(job 없는 선택자 · up · 출력 없는 job 은 건너뜀)",
			outputs, nil, 3,
		},
		{
			"이름이 바뀌어 어느 job 출력에도 없는 지표",
			map[string]string{
				"gateway-server": `spring_cloud_gateway_requests_seconds_count{httpStatusCode="200",routeId="trade-route"} 3` + "\n",
				"user-service":   `jvm_gc_max_data_size_bytes{application="user-service"} 2.6E8` + "\n",
			},
			[]string{"GcPressure: user-service 출력에 jvm_gc_live_data_size_bytes 없음"},
			3,
		},
		{
			"레이블 이름이 바뀐 지표",
			map[string]string{
				"gateway-server": `spring_cloud_gateway_requests_seconds_count{status="500",routeId="trade-route"} 3` + "\n",
				"user-service":   outputs["user-service"],
			},
			[]string{"GatewayErrors: gateway-server 출력의 spring_cloud_gateway_requests_seconds_count 에 레이블 httpStatusCode 없음"},
			3,
		},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			got, checked, err := problems([]byte(rules), c.outputs)
			if err != nil {
				t.Fatal(err)
			}
			if !slices.Equal(got, c.want) || checked != c.checked {
				t.Errorf("got %q %d, want %q %d", got, checked, c.want, c.checked)
			}
		})
	}
}

func TestProblemsBadYAML(t *testing.T) {
	if _, _, err := problems([]byte("groups: ["), outputs); err == nil {
		t.Error("깨진 규칙 파일인데 오류 없음")
	}
}

func TestFamilies(t *testing.T) {
	got := families(`# HELP x
x_total{a="1,2",b="q\"r"} 1
y 2
z{c=""} 3
`)
	if !got["x_total"]["a"] || !got["x_total"]["b"] || len(got["y"]) != 0 || !got["z"]["c"] {
		t.Errorf("families = %v", got)
	}
	if _, ok := got["y"]; !ok {
		t.Error("레이블 없는 지표 y 가 없음")
	}
}
