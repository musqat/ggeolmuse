package repocheck

import (
	"regexp"
	"testing"

	"sigs.k8s.io/yaml"
)

// ArgoCD 가 맞추는 부품과 부트스트랩 스크립트가 까는 부품의 버전이 같은지(다르면 클러스터를 다시 만들 때 버전이 바뀜)
func TestAddonVersionsMatchBetweenBootstrapAndArgoCD(t *testing.T) {
	type release struct {
		Chart   string `json:"chart"`
		Version string `json:"version"`
	}
	var apps struct {
		ArgoCD release            `json:"argocd"`
		Addons map[string]release `json:"addons"`
	}
	if err := yaml.Unmarshal([]byte(readRepoFile(t, "infra/k8s/argocd/apps/values.yaml")), &apps); err != nil {
		t.Fatal(err)
	}
	versions := readRepoFile(t, "infra/k8s/versions.env")
	for key, app := range map[string]release{
		"ARGOCD_CHART":         apps.ArgoCD,
		"METRICS_SERVER_CHART": apps.Addons["metrics-server"],
	} {
		t.Run(key, func(t *testing.T) {
			m := regexp.MustCompile(`(?m)^` + key + `=(\S+)$`).FindStringSubmatch(versions)
			if m == nil {
				t.Fatalf("versions.env 에 %s 없음", key)
			}
			if app.Version != m[1] {
				t.Errorf("versions.env 는 %s, ArgoCD 앱(%s)은 %q", m[1], app.Chart, app.Version)
			}
		})
	}
}
