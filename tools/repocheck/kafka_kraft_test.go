package repocheck

import (
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"testing"

	"sigs.k8s.io/yaml"
)

const kafkaTemplate = "infra/k8s/charts/ggeolmuse/templates/infrastructure/kafka.yaml"

// 브로커와 컨트롤러를 한 대가 맡고 ZooKeeper 리소스 없음
func TestKafkaRunsWithoutZookeeper(t *testing.T) {
	broker := readRepoFile(t, kafkaTemplate)
	mustContain(t, "kafka.yaml", broker,
		"process.roles=broker,controller",
		"authorizer.class.name=org.apache.kafka.metadata.authorizer.StandardAuthorizer",
		"allow.everyone.if.no.acl.found=false")

	if _, err := os.Stat(filepath.Join(repoRoot(t), "infra/k8s/charts/ggeolmuse/templates/infrastructure/zookeeper.yaml")); err == nil {
		t.Error("zookeeper.yaml 이 남음")
	}
	for _, path := range []string{
		kafkaTemplate,
		"infra/k8s/charts/ggeolmuse/templates/networkpolicy.yaml",
		"infra/k8s/charts/ggeolmuse/values.yaml",
		"infra/k8s/charts/ggeolmuse/values-prod.yaml",
		"infra/k8s/charts/ggeolmuse/values-kind.yaml",
	} {
		if strings.Contains(strings.ToLower(readRepoFile(t, path)), "zookeeper") {
			t.Errorf("%s 에 zookeeper 가 남음", path)
		}
	}
}

// 컨트롤러 리스너는 파드 안에서만 열고 계정으로 인증(이름 없는 접속은 super user 아님)
func TestKafkaControllerListenerIsLocalAndAuthenticated(t *testing.T) {
	broker := readRepoFile(t, kafkaTemplate)
	mustContain(t, "kafka.yaml", broker,
		"CONTROLLER://127.0.0.1:",
		"CONTROLLER:SASL_PLAINTEXT",
		"sasl.mechanism.controller.protocol=PLAIN")
	if strings.Contains(broker, "ANONYMOUS") {
		t.Error("kafka.yaml 의 super.users 에 이름 없는 접속(ANONYMOUS)")
	}
}

// 첫 기동 전에 계정을 모두 넣고(서비스가 토픽 작업보다 먼저 붙음), 바뀐 비밀번호는 토픽 작업이 다시 넣음
func TestKafkaAccountsComeFromOneList(t *testing.T) {
	const accounts = `range splitList " " (include "ggeolmuse.kafkaUsers" .)`
	mustContain(t, "kafka.yaml", readRepoFile(t, kafkaTemplate), accounts, "--add-scram", "--ignore-formatted")
	mustContain(t, "kafka-topics.yaml", readRepoFile(t, "infra/k8s/charts/ggeolmuse/templates/infrastructure/kafka-topics.yaml"),
		accounts, "--entity-type users", "--add-config-file")
}

// 포맷 도구가 찍는 계정 키 · 비밀번호는 파드 로그에 안 남음
func TestKafkaFormatLogHidesCredentials(t *testing.T) {
	mustContain(t, "kafka.yaml", readRepoFile(t, kafkaTemplate),
		"kafka-storage.sh @/tmp/format.args > /tmp/format.log 2>&1", `grep -vi 'scram\|password' /tmp/format.log`)
}

// 운영 · 로컬 · 통합 테스트가 같은 Kafka 이미지 버전
func TestKafkaImageVersionIsTheSameEverywhere(t *testing.T) {
	var values struct {
		Infrastructure struct {
			Kafka struct {
				Image string `json:"image"`
			} `json:"kafka"`
		} `json:"infrastructure"`
	}
	if err := yaml.Unmarshal([]byte(readRepoFile(t, "infra/k8s/charts/ggeolmuse/values.yaml")), &values); err != nil {
		t.Fatal(err)
	}
	// 차트는 패치판, 나머지는 같은 버전의 공식 이미지
	chart, _, _ := strings.Cut(values.Infrastructure.Kafka.Image, "@")
	version, ok := strings.CutPrefix(chart, "muscathan/patched-kafka:")
	if !ok {
		t.Fatalf("차트 Kafka 이미지 %q", chart)
	}
	want := "apache/kafka:" + version

	image := regexp.MustCompile(`(?:apache/kafka|confluentinc/[a-z-]+):[0-9][^\s"@]*`)
	files := append([]string{"infra/compose/docker-compose.yml"},
		repoFiles(t, "backend", func(name string) bool { return strings.HasSuffix(name, "IT.java") })...)
	found := 0
	for _, path := range files {
		for _, got := range image.FindAllString(readRepoFile(t, path), -1) {
			found++
			if got != want {
				t.Errorf("%s 의 Kafka 이미지 %s, 차트는 %s", path, got, want)
			}
		}
	}
	if found < 2 {
		t.Errorf("Kafka 이미지를 쓰는 곳 %d", found)
	}
}
