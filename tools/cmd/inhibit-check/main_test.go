package main

import (
	"strings"
	"testing"
)

const rules = `
groups:
  - rules:
      - alert: KafkaBrokerDown
        expr: x
      - alert: KafkaConsumerLag
`

func inhibit(source, target string) string {
	return `
spec:
  inhibitRules:
    - sourceMatch: [{name: alertname, value: ` + source + `}]
      targetMatch: [{name: alertname, matchType: "=~", value: "` + target + `"}]
`
}

func TestProblems(t *testing.T) {
	cases := []struct{ name, config, want string }{
		{"모두 있음", inhibit("KafkaBrokerDown", "KafkaConsumerLag"), ""},
		{"여파 이름 오타", inhibit("KafkaBrokerDown", "KafkaConsumerLag|KafkaLag"), "KafkaLag 가 규칙 파일에 없음"},
		{"원인 이름 오타", inhibit("KafkaDown", "KafkaConsumerLag"), "KafkaDown 가 규칙 파일에 없음"},
		{"자기 자신을 억제", inhibit("KafkaBrokerDown", "KafkaBrokerDown"), "원인과 여파에 같이 있음"},
		{"이름 없는 조건", "spec: {inhibitRules: [{sourceMatch: [{name: severity, value: critical}]}]}", "alertname 없음"},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			_, found, err := problems(c.config, rules)
			if err != nil {
				t.Fatal(err)
			}
			got := strings.Join(found, "\n")
			if (c.want == "") != (got == "") || !strings.Contains(got, c.want) {
				t.Fatalf("결과 %q, 기대 %q", got, c.want)
			}
		})
	}
	if _, _, err := problems("spec: {}", rules); err == nil {
		t.Fatal("억제 규칙이 없는데 오류가 없음")
	}
}
