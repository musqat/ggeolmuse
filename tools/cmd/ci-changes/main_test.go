package main

import (
	"os"
	"os/exec"
	"path/filepath"
	"slices"
	"strings"
	"testing"
)

func TestPick(t *testing.T) {
	cases := []struct {
		name  string
		push  bool
		files []string
		want  changes
	}{
		{"push: 전부", true, nil, changes{javaServices, true, true, true, true}},
		{"user-service 파일: user-service", false, []string{"backend/user-service/src/main/java/A.java"},
			changes{[]string{"user-service"}, false, false, false, true}},
		{"trade-service 테스트 파일: trade-service", false, []string{"backend/trade-service/src/test/java/T.java"},
			changes{[]string{"trade-service"}, false, false, false, true}},
		{"공용 모듈: 자바 전부", false, []string{"backend/ggeolmuse-common/src/main/java/C.java"},
			changes{javaServices, false, false, false, true}},
		{"BOM · messaging · 상위 pom: 자바 전부", false, []string{"backend/ggeolmuse-bom/pom.xml", "backend/messaging/x", "backend/pom.xml"},
			changes{javaServices, false, false, false, true}},
		{"user-service pom: user-service", false, []string{"backend/user-service/pom.xml"}, changes{[]string{"user-service"}, false, false, false, true}},
		{"CI 설정: config-server · E2E", false, []string{".github/workflows/ci.yml"}, changes{[]string{"config-server"}, false, false, false, true}},
		{"공용 액션: 전부", false, []string{".github/actions/trivy-image-scan/action.yml"}, changes{javaServices, true, true, true, true}},
		{"메이븐 설정: 전부", false, []string{".mvn/ci-settings.xml"}, changes{javaServices, true, true, true, true}},
		{"ci-changes 명령: config-server · E2E", false, []string{"tools/cmd/ci-changes/main.go"}, changes{[]string{"config-server"}, false, false, false, true}},
		{"CI 설정과 프론트가 같이: config-server · 프론트 · E2E", false, []string{".github/workflows/ci.yml", "frontend-web/src/App.tsx"},
			changes{[]string{"config-server"}, true, false, false, true}},
		{"릴리스 워크플로: 없음", false, []string{".github/workflows/release.yml"}, changes{[]string{}, false, false, false, false}},
		{"lombok 설정: 자바 전부", false, []string{"backend/lombok.config"}, changes{javaServices, false, false, false, true}},
		{"내부 API 계약 파일: 자바 전부 · 채팅", false, []string{"backend/contracts/market-internal/price.json"}, changes{javaServices, false, true, false, true}},
		{"프론트 파일: 프론트", false, []string{"frontend-web/src/App.tsx"}, changes{[]string{}, true, false, false, true}},
		{"채팅 파일: 채팅", false, []string{"backend/chat-service/app/main.py"}, changes{[]string{}, false, true, false, true}},
		{"채팅 커버리지 명령: 채팅", false, []string{"tools/cmd/chat-coverage/main.go"}, changes{[]string{}, false, true, false, false}},
		{"문서: 없음", false, []string{"docs/DEPLOY.md", "README.md"}, changes{[]string{}, false, false, false, false}},
		{"바뀐 파일 없음: 없음", false, nil, changes{[]string{}, false, false, false, false}},
		{"운영 차트 · 클러스터 · terraform · Cloudflare: E2E 없음", false,
			[]string{"infra/k8s/charts/ggeolmuse/values-prod.yaml", "infra/k8s/argocd/apps/values.yaml", "infra/terraform/ops/rds-alarms.tf", "infra/cloudflare/offline-notice/worker.js"},
			changes{[]string{}, false, false, false, false}},
		{"다른 워크플로 · Dependabot · 운영 도구 · 리포 검사: E2E 없음", false,
			[]string{".github/workflows/security.yml", ".github/dependabot.yml", "tools/cmd/rollout-check/main.go", "tools/repocheck/pins_test.go"},
			changes{[]string{}, false, false, false, false}},
		{"스택과 상관없는 루트 설정 파일: E2E 없음", false,
			[]string{".gitleaksignore", ".trivyignore", ".gitignore", ".git-blame-ignore-revs"},
			changes{[]string{}, false, false, false, false}},
		{"compose · E2E 테스트: E2E", false, []string{"infra/compose/docker-compose.e2e.yml"}, changes{[]string{}, false, false, false, true}},
		{"알림 규칙만: E2E(앱 지표 대조)", false, []string{"infra/k8s/charts/ggeolmuse/templates/monitoring/prometheusrule.yaml"},
			changes{[]string{}, false, false, false, true}},
		{"서비스별 알림 규칙 조각만: E2E(앱 지표 대조)", false, []string{"infra/k8s/charts/ggeolmuse/templates/monitoring/rules/_trade-settlement.tpl"},
			changes{[]string{}, false, false, false, true}},
		{"앱 지표 대조 명령: E2E", false, []string{"tools/cmd/app-metrics/main.go"}, changes{[]string{}, false, false, false, true}},
		{"알림 규칙 단위 테스트만: E2E 없음", false, []string{"infra/k8s/monitoring/alert-rules-test/trade-settlement.yaml"},
			changes{[]string{}, false, false, false, false}},
		{"E2E 테스트 파일: E2E", false, []string{"tests/e2e/specs/trade.spec.ts"}, changes{[]string{}, false, false, false, true}},
		{"인프라와 서비스가 같이: E2E", false, []string{"infra/k8s/charts/ggeolmuse/values.yaml", "backend/user-service/A.java"},
			changes{[]string{"user-service"}, false, false, false, true}},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			got := pick(c.push, c.files)
			if !slices.Equal(got.services, c.want.services) || got.frontend != c.want.frontend ||
				got.chat != c.want.chat || got.all != c.want.all || got.e2e != c.want.e2e {
				t.Fatalf("고른 것 %+v, 기대 %+v", got, c.want)
			}
		})
	}
}

// GITHUB_OUTPUT 에 쓰는 네 줄(서비스는 JSON 배열, 빈 배열도 [])
func TestWrite(t *testing.T) {
	var out strings.Builder
	write(&out, changes{services: []string{"config-server", "user-service"}, frontend: true, e2e: true})
	if want := "services=[\"config-server\",\"user-service\"]\nfrontend=true\nchat=false\ne2e=true\n"; out.String() != want {
		t.Fatalf("출력 %q, 기대 %q", out.String(), want)
	}
	out.Reset()
	write(&out, pick(false, nil))
	if want := "services=[]\nfrontend=false\nchat=false\ne2e=false\n"; out.String() != want {
		t.Fatalf("빈 출력 %q, 기대 %q", out.String(), want)
	}
}

// 갈라진 뒤 PR 쪽에서 바뀐 파일만(master 쪽 변경 제외, 한글 경로는 따옴표 없이)
func TestChangedFiles(t *testing.T) {
	if _, err := exec.LookPath("git"); err != nil {
		t.Skip("git 없음")
	}
	dir := t.TempDir()
	git := func(args ...string) string {
		out, err := exec.Command("git", append([]string{"-C", dir}, args...)...).CombinedOutput()
		if err != nil {
			t.Fatalf("git %v: %v\n%s", args, err, out)
		}
		return strings.TrimSpace(string(out))
	}
	put := func(path string) {
		full := filepath.Join(dir, filepath.FromSlash(path))
		if err := os.MkdirAll(filepath.Dir(full), 0o755); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(full, []byte(path), 0o644); err != nil {
			t.Fatal(err)
		}
	}
	git("init", "-q")
	git("config", "user.name", "t")
	git("config", "user.email", "t@example.com")
	put("README.md")
	git("add", "-A")
	git("commit", "-qm", "base")
	base := git("rev-parse", "HEAD")
	git("checkout", "-q", "-b", "pr")
	put("frontend-web/public/로고.png")
	put("backend/user-service/A.java")
	git("add", "-A")
	git("commit", "-qm", "pr")
	head := git("rev-parse", "HEAD")
	git("checkout", "-q", base)
	put("backend/trade-service/T.java")
	git("add", "-A")
	git("commit", "-qm", "master moved")
	master := git("rev-parse", "HEAD")

	files, err := changedFiles(dir, master, head)
	if err != nil {
		t.Fatal(err)
	}
	slices.Sort(files)
	if want := []string{"backend/user-service/A.java", "frontend-web/public/로고.png"}; !slices.Equal(files, want) {
		t.Fatalf("바뀐 파일 %q, 기대 %q", files, want)
	}
	if got := pick(false, files); !got.frontend || !slices.Equal(got.services, []string{"user-service"}) {
		t.Fatalf("고른 것 %+v", got)
	}
}

// kind 3노드 올려 보기는 PR 에서 차트 · kind · 부품 · 그 워크플로가 바뀔 때만(push 는 주간 실행이 맡음)
func TestKindCheck(t *testing.T) {
	cases := []struct {
		name  string
		push  bool
		files []string
		want  bool
	}{
		{"push: 안 함", true, nil, false},
		{"앱 차트 값: 함", false, []string{"infra/k8s/charts/ggeolmuse/values-prod.yaml"}, true},
		{"차트 템플릿: 함", false, []string{"infra/k8s/charts/ggeolmuse/templates/pdb.yaml"}, true},
		{"kind 스크립트: 함", false, []string{"infra/k8s/kind/check.sh"}, true},
		{"부품 설치 · 매니페스트 · 버전: 함", false, []string{"infra/k8s/bootstrap/addons.sh", "infra/k8s/addons/calico.yaml", "infra/k8s/versions.env"}, true},
		{"kind 워크플로: 함", false, []string{".github/workflows/kind.yml"}, true},
		{"ArgoCD 묶음 · 모니터링 값: 안 함", false, []string{"infra/k8s/argocd/apps/values.yaml", "infra/k8s/monitoring/prometheus-values.yaml"}, false},
		{"CI 설정 · 서비스 코드: 안 함", false, []string{".github/workflows/ci.yml", "backend/user-service/A.java"}, false},
		{"노드 부트스트랩: 안 함", false, []string{"infra/k8s/bootstrap/kubeadm-config.yaml"}, false},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			if got := kindCheck(c.push, c.files); got != c.want {
				t.Fatalf("kind %t, 기대 %t", got, c.want)
			}
		})
	}
}

// 매니페스트 · terraform · 노드 스크립트 검사는 PR 에서 그 파일이나 CI 설정이 바뀔 때만, push 는 전부
func TestInfraChecks(t *testing.T) {
	cases := []struct {
		name  string
		push  bool
		files []string
		want  infra
	}{
		{"push: 전부", true, nil, infra{true, true, true}},
		{"서비스 · 프론트 · 문서: 없음", false, []string{"backend/user-service/A.java", "frontend-web/src/App.tsx", "README.md"}, infra{}},
		{"CI 설정: 전부", false, []string{".github/workflows/ci.yml"}, infra{true, true, true}},
		{"차트: 매니페스트", false, []string{"infra/k8s/charts/ggeolmuse/values-prod.yaml"}, infra{manifests: true}},
		{"알림 규칙 테스트: 매니페스트", false, []string{"infra/k8s/monitoring/alert-rules-test/trade.yaml"}, infra{manifests: true}},
		{"compose realm: 매니페스트", false, []string{"infra/compose/keycloak/custom-realm.json"}, infra{manifests: true}},
		{"검사 명령: 매니페스트", false, []string{"tools/cmd/netpol-check/main.go"}, infra{manifests: true}},
		{"Trivy 설치 액션: 매니페스트", false, []string{".github/actions/install-trivy/action.yml"}, infra{manifests: true}},
		{"terraform: terraform", false, []string{"infra/terraform/cluster/main.tf"}, infra{terraform: true}},
		{"노드 스크립트 · 버전: 매니페스트 · 노드 스크립트", false, []string{"infra/k8s/bootstrap/common.sh", "infra/k8s/versions.env"},
			infra{manifests: true, nodes: true}},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			if got := infraChecks(c.push, c.files); got != c.want {
				t.Fatalf("고른 것 %+v, 기대 %+v", got, c.want)
			}
		})
	}
}
