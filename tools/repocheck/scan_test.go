package repocheck

import (
	"fmt"
	"regexp"
	"strings"
	"testing"

	"sigs.k8s.io/yaml"
)

// 스캔이 고친 버전 없는 취약점을 빼고, 판정은 남은 fail-severity(기본 CRITICAL) 가 있으면 Trivy 종료 코드로 실패
func TestImageScanFailsOnFixableCritical(t *testing.T) {
	action := readRepoFile(t, ".github/actions/trivy-image-scan/action.yml")
	for _, want := range []string{"ignore-unfixed: true", "trivy convert --format table --severity ${{ inputs.fail-severity }} --exit-code 1", "default: CRITICAL"} {
		if !strings.Contains(action, want) {
			t.Errorf("이미지 스캔 action 에 %q 없음", want)
		}
	}
	if strings.Contains(action, "python3") {
		t.Error("이미지 스캔 판정이 파이썬 스크립트를 부름")
	}
}

// 스캔 결과를 Security 탭에 올리는 잡은 security-events 쓰기 권한이 있고, 권한이 없는 잡은 올리기를 끔
func TestScanUploadsNeedSecurityEventsWrite(t *testing.T) {
	mustContain(t, "trivy-image-scan", readRepoFile(t, ".github/actions/trivy-image-scan/action.yml"),
		"  upload:\n", "if: always() && inputs.upload == 'true'")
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
				if step.Uses != "./.github/actions/trivy-image-scan" {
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

// 운영 이미지 스캔의 Security 탭 범주는 저장소 경로 · 태그 없이 이미지마다 하나
func TestWeeklyScanReportsOneCategoryPerService(t *testing.T) {
	mustContain(t, "security.yml prod-images-scan", job(t, workflow(t, "security.yml"), "prod-images-scan"),
		`name=prod-$(sed -E 's#^.*/##; s#[:@].*##' <<<"$IMAGE")`)
}

// 운영 렌더의 모든 이미지를 검사(서비스 이미지만 고르지 않음)
func TestWeeklyScanCoversEveryProdImage(t *testing.T) {
	list := job(t, workflow(t, "security.yml"), "prod-images")
	mustContain(t, "security.yml prod-images", list, `grep -oE 'image: "?[^" ]+'`)
	if strings.Contains(list, `muscathan/[^" ]+`) {
		t.Error("security.yml prod-images 가 서비스 이미지만 고름")
	}
}

// 서비스 이미지는 고친 버전이 나온 HIGH 도, 가져다 쓰는 이미지는 CRITICAL 만 실패(HIGH 는 Security 탭)
func TestProdImageScanFailsOnFixableHigh(t *testing.T) {
	action := readRepoFile(t, ".github/actions/trivy-image-scan/action.yml")
	mustContain(t, "trivy-image-scan", action, "fail-severity:", "--severity ${{ inputs.fail-severity }}")
	mustContain(t, "security.yml prod-images", job(t, workflow(t, "security.yml"), "prod-images"),
		`if startswith("muscathan/") then "CRITICAL,HIGH" else "CRITICAL" end`)
	mustContain(t, "security.yml prod-images-scan", job(t, workflow(t, "security.yml"), "prod-images-scan"),
		"fail-severity: ${{ matrix.target.fail }}")
}

// 고칠 판으로 못 올리는 Kafka · ZooKeeper 만 이미지 단위로 판정을 빼고 Security 탭에는 올림(.trivyignore 는 모든 이미지에 걸려 우리 이미지의 같은 CVE 도 가림)
func TestProdImageScanAcceptsOnlyKafkaImages(t *testing.T) {
	list := job(t, workflow(t, "security.yml"), "prod-images")
	mustContain(t, "security.yml prod-images", list,
		`accepted: (startswith("confluentinc/cp-kafka:") or startswith("confluentinc/cp-zookeeper:"))`)
	scan := job(t, workflow(t, "security.yml"), "prod-images-scan")
	mustContain(t, "security.yml prod-images-scan", scan, "judge: ${{ !matrix.target.accepted }}")
	action := readRepoFile(t, ".github/actions/trivy-image-scan/action.yml")
	mustContain(t, "trivy-image-scan", action, "judge:", "if: inputs.judge == 'true'")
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
