// ci-changes 는 CI 가 빌드 · 테스트할 대상과 E2E · 인프라 검사를 돌릴지 고른다(master push 는 전부, PR 은 바뀐 폴더만)
package main

import (
	"encoding/json"
	"flag"
	"fmt"
	"io"
	"os"
	"os/exec"
	"slices"
	"strings"
)

// CI 이미지 빌드 대상인 자바 서비스(채팅 · 프론트는 따로)
var javaServices = []string{"config-server", "gateway-server", "user-service", "trade-service", "market-data-service", "backtest-service"}

// 바뀌면 PR 도 전부 빌드(공용 액션 · 메이븐 설정)
var everything = []string{".github/actions/", ".mvn/"}

// CI 설정 · 고르기 명령, 바뀌면 PR 에서 가장 짧은 서비스 하나(config-server)와 E2E 로 잡이 도는지 확인
var ciSetup = []string{".github/workflows/ci.yml", "tools/cmd/ci-changes/"}

// 바뀌면 자바 서비스 전부
var sharedJava = []string{"backend/ggeolmuse-bom/", "backend/ggeolmuse-common/", "backend/messaging/", "backend/pom.xml", "backend/lombok.config",
	"backend/contracts/"}

// 바뀌면 채팅 테스트 · 이미지(chat-service · chat-coverage)
var chatPaths = []string{"backend/chat-service/", "tools/cmd/chat-coverage/", "backend/contracts/"}

// E2E 스택(docker-compose)에 들어가지 않는 문서 · 운영 차트 · 인프라 · 검사 도구 · 루트 설정 파일(위 전부 빌드 경로는 제외)
var noE2E = []string{"docs/", "infra/k8s/", "infra/terraform/", "infra/cloudflare/", ".github/", "tools/",
	".gitleaksignore", ".trivyignore", ".gitignore", ".git-blame-ignore-revs"}

// 바뀌면 E2E 잡의 앱 지표 대조를 돌림(운영 알림 규칙 · 대조 명령)
var appMetricPaths = []string{"infra/k8s/charts/ggeolmuse/templates/monitoring/prometheusrule.yaml",
	"infra/k8s/charts/ggeolmuse/templates/monitoring/rules/", "tools/cmd/app-metrics/"}

// 바뀌면 PR 에서 kind 3노드에 앱 차트를 올려 봄(kind 가 쓰는 차트 · 스크립트 · 부품 · 버전 · 그 워크플로)
var kindPaths = []string{"infra/k8s/charts/", "infra/k8s/kind/", "infra/k8s/addons/", "infra/k8s/bootstrap/addons.sh",
	"infra/k8s/versions.env", ".github/workflows/kind.yml"}

// 바뀌면 PR 에서 매니페스트 검사(차트 · 클러스터 매니페스트 · 모니터링 · compose realm · 검사 명령)
var manifestPaths = []string{"infra/k8s/", "infra/compose/", "tools/", ".github/actions/"}

// 바뀌면 PR 에서 노드 · kind 스크립트 검사
var nodePaths = []string{"infra/k8s/bootstrap/", "infra/k8s/kind/", "infra/k8s/addons/", "infra/k8s/kubeconform.sh", "infra/k8s/versions.env"}

// infra 는 돌릴 인프라 검사(매니페스트 · terraform · 노드 스크립트)
type infra struct {
	manifests bool
	terraform bool
	nodes     bool
}

// changes 는 빌드할 자바 서비스 · 프론트 · 채팅, 전부 빌드하는지, E2E 를 돌리는지
type changes struct {
	services []string
	frontend bool
	chat     bool
	all      bool
	e2e      bool
}

func main() {
	event := flag.String("event", "", "GitHub 이벤트 이름(pull_request 면 바뀐 폴더만)")
	base := flag.String("base", "", "PR 의 베이스 커밋")
	head := flag.String("head", "HEAD", "PR 쪽 커밋")
	flag.Parse()

	var files []string
	if *event == "pull_request" {
		var err error
		if files, err = changedFiles(".", *base, *head); err != nil {
			fmt.Fprintln(os.Stderr, "FAIL ", err)
			os.Exit(1)
		}
	}
	c := pick(*event != "pull_request", files)
	kind := kindCheck(*event != "pull_request", files)
	checks := infraChecks(*event != "pull_request", files)
	write(os.Stdout, c)
	fmt.Fprintf(os.Stdout, "kind=%t\nmanifests=%t\nterraform=%t\nnodes=%t\n", kind, checks.manifests, checks.terraform, checks.nodes)
	fmt.Fprintf(os.Stderr, "event=%s all=%t services=%v frontend=%t chat=%t e2e=%t kind=%t infra=%+v\n", *event, c.all, c.services, c.frontend,
		c.chat, c.e2e, kind, checks)
}

// pick 은 push 면 전부, PR 이면 바뀐 파일로 고른 빌드 대상
func pick(push bool, files []string) changes {
	all := push || slices.ContainsFunc(files, func(f string) bool { return under(f, everything) })
	c := changes{services: []string{}, all: all}
	shared := slices.ContainsFunc(files, func(f string) bool { return under(f, sharedJava) })
	setup := slices.ContainsFunc(files, func(f string) bool { return under(f, ciSetup) })
	for _, svc := range javaServices {
		if all || shared || setup && svc == "config-server" || slices.ContainsFunc(files, func(f string) bool { return strings.HasPrefix(f, "backend/"+svc+"/") }) {
			c.services = append(c.services, svc)
		}
	}
	c.frontend = all || slices.ContainsFunc(files, func(f string) bool { return strings.HasPrefix(f, "frontend-web/") })
	c.chat = all || slices.ContainsFunc(files, func(f string) bool { return under(f, chatPaths) })
	c.e2e = all || setup || slices.ContainsFunc(files, func(f string) bool {
		return under(f, appMetricPaths) || !under(f, noE2E) && !strings.HasSuffix(f, ".md")
	})
	return c
}

// kindCheck 는 PR 에서 kind 가 쓰는 파일이 바뀌었는지(push 는 주간 실행이 맡아 false)
func kindCheck(push bool, files []string) bool {
	return !push && slices.ContainsFunc(files, func(f string) bool { return under(f, kindPaths) })
}

// infraChecks 는 push 면 전부, PR 이면 그 파일이나 CI 설정이 바뀐 검사만
func infraChecks(push bool, files []string) infra {
	changed := func(paths []string) bool {
		return push || slices.ContainsFunc(files, func(f string) bool { return under(f, ciSetup) || under(f, paths) })
	}
	return infra{manifests: changed(manifestPaths), terraform: changed([]string{"infra/terraform/"}), nodes: changed(nodePaths)}
}

// 폴더(끝이 /)면 그 아래, 파일이면 같은 경로
func under(file string, paths []string) bool {
	return slices.ContainsFunc(paths, func(p string) bool {
		if strings.HasSuffix(p, "/") {
			return strings.HasPrefix(file, p)
		}
		return file == p
	})
}

// write 는 GITHUB_OUTPUT 에 services(JSON 배열) · frontend · chat · e2e 네 줄
func write(w io.Writer, c changes) {
	services, _ := json.Marshal(c.services)
	fmt.Fprintf(w, "services=%s\nfrontend=%t\nchat=%t\ne2e=%t\n", services, c.frontend, c.chat, c.e2e)
}

// changedFiles 는 base 에서 갈라진 뒤 head 쪽에서 바뀐 파일(옮긴 파일은 두 경로, 한글 경로는 따옴표 없이)
func changedFiles(dir, base, head string) ([]string, error) {
	out, err := exec.Command("git", "-C", dir, "-c", "core.quotePath=false",
		"diff", "--no-renames", "--name-only", base+"..."+head).Output()
	if err != nil {
		return nil, fmt.Errorf("git diff %s...%s: %w", base, head, err)
	}
	var files []string
	for _, line := range strings.Split(string(out), "\n") {
		if line = strings.TrimSpace(line); line != "" {
			files = append(files, line)
		}
	}
	return files, nil
}
