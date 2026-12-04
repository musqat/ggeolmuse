package repocheck

import (
	"regexp"
	"slices"
	"strings"
	"testing"

	"sigs.k8s.io/yaml"
)

var (
	// @KafkaListener 의 구독 토픽
	listenTopic = regexp.MustCompile(`topics\s*=\s*"([^"]+)"`)
	// 프로듀서의 발행 토픽 상수
	produceTopic = regexp.MustCompile(`String\s+\w*TOPIC\w*\s*=\s*"([^"]+)"`)
)

// kafkaAccount 는 값 파일의 서비스 Kafka 계정(발행 · 구독 토픽)
type kafkaAccount struct {
	Produce []string `json:"produce"`
	Consume []string `json:"consume"`
}

func TestKafkaAclsMatchCode(t *testing.T) {
	var values struct {
		Infrastructure struct {
			Kafka struct {
				Sasl struct {
					Accounts map[string]kafkaAccount `json:"accounts"`
				} `json:"sasl"`
			} `json:"kafka"`
		} `json:"infrastructure"`
	}
	if err := yaml.Unmarshal([]byte(readRepoFile(t, "infra/k8s/charts/ggeolmuse/values.yaml")), &values); err != nil {
		t.Fatal(err)
	}
	accounts := values.Infrastructure.Kafka.Sasl.Accounts

	for _, svc := range []string{"user-service", "trade-service", "market-data-service", "backtest-service"} {
		var produce, consume []string
		for _, path := range repoFiles(t, "backend/"+svc+"/src/main", func(name string) bool { return strings.HasSuffix(name, ".java") }) {
			text := readRepoFile(t, path)
			for _, m := range listenTopic.FindAllStringSubmatch(text, -1) {
				consume = append(consume, m[1])
			}
			for _, m := range produceTopic.FindAllStringSubmatch(text, -1) {
				produce = append(produce, m[1])
			}
		}
		account, ok := accounts[svc]
		if !ok {
			t.Errorf("%s: 값 파일 infrastructure.kafka.sasl.accounts 에 계정 없음", svc)
			continue
		}
		if got, want := sorted(account.Produce), sorted(produce); !slices.Equal(got, want) {
			t.Errorf("%s 발행 ACL %v, 코드 %v", svc, got, want)
		}
		if got, want := sorted(account.Consume), sorted(consume); !slices.Equal(got, want) {
			t.Errorf("%s 구독 ACL %v, 코드 %v", svc, got, want)
		}
	}
}

// sorted 는 겹치지 않게 정렬한 사본
func sorted(list []string) []string {
	out := slices.Clone(list)
	slices.Sort(out)
	return slices.Compact(out)
}
