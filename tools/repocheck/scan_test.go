package repocheck

import (
	"fmt"
	"regexp"
	"strings"
	"testing"

	"sigs.k8s.io/yaml"
)

// 스캔 결과를 Security 탭에 올리는 잡은 security-events 쓰기 권한이 있고, 권한이 없는 잡은 올리기를 끔
func TestScanUploadsNeedSecurityEventsWrite(t *testing.T) {
	mustContain(t, "trivy-image-scan", readRepoFile(t, ".github/actions/trivy-image-scan/action.yml"),
		"  upload:\n", "if: always() && inputs.upload == 'true'")
	mustContain(t, "app-image", readRepoFile(t, appImageAction), "        upload: ${{ inputs.upload }}\n")
	scans := 0
	for _, path := range repoFiles(t, ".github/workflows", func(name string) bool { return strings.HasSuffix(name, ".yml") }) {
		var wf struct {
			Permissions map[string]string `json:"permissions"`
			Jobs        map[string]struct {
				Permissions map[string]string `json:"permissions"`
				Steps       []struct {
					Uses string         `json:"uses"`
					With map[string]any `json:"with"`
				} `json:"steps"`
			} `json:"jobs"`
		}
		if err := yaml.Unmarshal([]byte(readRepoFile(t, path)), &wf); err != nil {
			t.Fatalf("%s: %v", path, err)
		}
		for name, j := range wf.Jobs {
			perms := j.Permissions
			if perms == nil {
				perms = wf.Permissions
			}
			for _, step := range j.Steps {
				if step.Uses != "./.github/actions/trivy-image-scan" && step.Uses != "./.github/actions/app-image" {
					continue
				}
				scans++
				if fmt.Sprint(step.With["upload"]) != "false" && perms["security-events"] != "write" {
					t.Errorf("%s %s: 스캔 결과를 올리는데 security-events 쓰기 권한 없음", path, name)
				}
			}
		}
	}
	if scans == 0 {
		t.Fatal("이미지 스캔 액션을 쓰는 잡 없음")
	}
}

// 고친 판이 kafbat 릴리스에 없는 동안 운영 kafka-ui 꺼 둠(로컬 · kind 는 켬)
func TestProdKafkaUiStaysOffUntilFixedRelease(t *testing.T) {
	var prod struct {
		Infrastructure struct {
			KafkaUi struct {
				Enabled *bool `json:"enabled"`
			} `json:"kafkaUi"`
		} `json:"infrastructure"`
	}
	if err := yaml.Unmarshal([]byte(readRepoFile(t, "infra/k8s/charts/ggeolmuse/values-prod.yaml")), &prod); err != nil {
		t.Fatal(err)
	}
	if on := prod.Infrastructure.KafkaUi.Enabled; on == nil || *on {
		t.Error("values-prod.yaml 의 infrastructure.kafkaUi.enabled 가 false 아님")
	}
	if regexp.MustCompile(`service: kafka-ui\b`).MatchString(readRepoFile(t, "infra/k8s/charts/ggeolmuse/values-prod.yaml")) {
		t.Error("values-prod.yaml 의 외부 진입 경로가 꺼 둔 kafka-ui 를 가리킴")
	}
}
