package repocheck

import (
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"slices"
	"sort"
	"strconv"
	"strings"
	"testing"

	"sigs.k8s.io/yaml"
)

var (
	cacheSave = regexp.MustCompile(`- name: [^\n]*\n(?:\s+id: [^\n]*\n)?\s+if: ([^\n]*)\n\s+uses: actions/cache/save@`)
	cacheTo   = regexp.MustCompile(`cache-to: ([^\n]*)`)
	trigger   = regexp.MustCompile(`(?m)^  (\w+):`)
)

// 워크플로 파일 내용
func workflow(t *testing.T, name string) string {
	t.Helper()
	return readRepoFile(t, filepath.Join(".github", "workflows", name))
}

// 들여쓰기 두 칸 뒤 잡 이름 · 주석 · 목록이 오는 줄(다음 잡의 시작)
func isJobHead(line string) bool {
	if len(line) < 3 || !strings.HasPrefix(line, "  ") {
		return false
	}
	c := line[2]
	return c == '#' || c == '-' || c == '_' || ('a' <= c && c <= 'z') || ('A' <= c && c <= 'Z') || ('0' <= c && c <= '9')
}

// 잡 하나의 줄(다음 잡 · 주석 머리 전까지)
func job(t *testing.T, wf, name string) string {
	t.Helper()
	lines := strings.SplitAfter(wf, "\n")
	start := slices.Index(lines, "  "+name+":\n")
	if start < 0 {
		t.Fatalf("잡 %s 없음", name)
	}
	var b strings.Builder
	for _, line := range lines[start+1:] {
		if isJobHead(line) {
			break
		}
		b.WriteString(line)
	}
	return b.String()
}

func mustContain(t *testing.T, where, text string, wants ...string) {
	t.Helper()
	for _, want := range wants {
		if !strings.Contains(text, want) {
			t.Errorf("%s 에 %q 없음", where, want)
		}
	}
}

func TestE2EIsACIJobWithTheRequiredCheckName(t *testing.T) {
	if _, err := os.Stat(filepath.Join(repoRoot(t), ".github", "workflows", "e2e.yml")); err == nil {
		t.Error("e2e.yml 이 따로 있음")
	}
	mustContain(t, "e2e 잡", job(t, workflow(t, "ci.yml"), "e2e"), "    name: E2E\n")
}

func TestE2EFollowsTheChangesPick(t *testing.T) {
	ci := workflow(t, "ci.yml")
	mustContain(t, "e2e 잡", job(t, ci, "e2e"), "    needs: changes\n", "needs.changes.outputs.e2e != 'false'")
	mustContain(t, "changes 잡", job(t, ci, "changes"), "e2e: ${{ steps.pick.outputs.e2e }}")
	if strings.Contains(ci, "e2e-changes:") {
		t.Error("e2e-changes 잡이 남아 있음")
	}
}

func TestCICallsReleaseAfterChecksAndE2EOnPush(t *testing.T) {
	mustContain(t, "release 잡", job(t, workflow(t, "ci.yml"), "release"),
		"uses: ./.github/workflows/release.yml", "needs: [ci-result, e2e, release-check]", "github.event_name == 'push'", "secrets: inherit")
}

func TestReleaseOnlyWhenTheMergedPRCheckedAService(t *testing.T) {
	ci := workflow(t, "ci.yml")
	mustContain(t, "release-check 잡", job(t, ci, "release-check"), "go run ./cmd/release-plan -checked")
	mustContain(t, "release 잡", job(t, ci, "release"),
		"needs.release-check.outputs.release == 'true'", "pr: ${{ needs.release-check.outputs.pr }}")
	mustContain(t, "release.yml", workflow(t, "release.yml"), "    inputs:\n      pr:")
}

// master push 에서 건너뛴 앞 잡(kind)이 있어도 ci-result · E2E 결과로 릴리스 판단
func TestReleaseIsNotSkippedBySkippedUpstreamJobs(t *testing.T) {
	mustContain(t, "release 잡", job(t, workflow(t, "ci.yml"), "release"), "if: ${{ !cancelled() && ")
}

// 잡 하나의 단계 run 스크립트
func stepRun(t *testing.T, wf, jobName, stepName string) string {
	t.Helper()
	var parsed struct {
		Jobs map[string]struct {
			Steps []struct {
				Name string `json:"name"`
				Run  string `json:"run"`
			} `json:"steps"`
		} `json:"jobs"`
	}
	if err := yaml.Unmarshal([]byte(wf), &parsed); err != nil {
		t.Fatal(err)
	}
	for _, step := range parsed.Jobs[jobName].Steps {
		if step.Name == stepName {
			return step.Run
		}
	}
	t.Fatalf("잡 %s 에 단계 %s 없음", jobName, stepName)
	return ""
}

// 릴리스 계획 요약이 수동 실행 · 머지 실행 모두 끝까지 돌고 실행 방식을 적음
func TestReleaseSummaryRunsForManualAndMergeRuns(t *testing.T) {
	script := stepRun(t, workflow(t, "release.yml"), "plan", "릴리스 계획 요약")
	for event, want := range map[string]string{"workflow_dispatch": "(수동 실행)", "push": "(머지 #580)"} {
		summary := filepath.Join(t.TempDir(), "summary.md")
		cmd := exec.Command("bash", "--noprofile", "--norc", "-e", "-o", "pipefail", "-c", script)
		cmd.Env = append(os.Environ(), "GITHUB_EVENT_NAME="+event, "GITHUB_STEP_SUMMARY="+summary, "SHA=5d2e0785c47f", "PR=580",
			`SERVICES=["user-service"]`, `TAGS={"user-service":"3.0.6"}`, "HELD=[]", "UNCHANGED=[]")
		if out, err := cmd.CombinedOutput(); err != nil {
			t.Errorf("%s 실행 실패: %v\n%s", event, err, out)
			continue
		}
		got, err := os.ReadFile(summary)
		if err != nil {
			t.Fatal(err)
		}
		mustContain(t, event+" 요약", string(got), want, "user-service 3.0.6")
	}
}

func TestPRRunsOnlyReadCaches(t *testing.T) {
	ci := workflow(t, "ci.yml")
	if strings.Contains(ci, "uses: actions/cache@") {
		t.Error("읽기 · 저장을 같이 하는 actions/cache 를 씀")
	}
	saves := cacheSave.FindAllStringSubmatch(ci, -1)
	if restores := strings.Count(ci, "uses: actions/cache/restore@"); len(saves) != restores {
		t.Errorf("캐시 저장 %d · 읽기 %d", len(saves), restores)
	}
	for _, s := range saves {
		if !strings.Contains(s[1], "github.event_name == 'push'") {
			t.Errorf("push 가 아니어도 캐시를 저장함: %s", s[1])
		}
	}
	tos := cacheTo.FindAllStringSubmatch(ci, -1)
	if len(tos) == 0 {
		t.Error("빌드 캐시 저장(cache-to) 없음")
	}
	for _, to := range tos {
		if !strings.Contains(to[1], "github.event_name == 'push'") {
			t.Errorf("push 가 아니어도 빌드 캐시를 저장함: %s", to[1])
		}
	}
}

// compose 로 빌드하는 서비스마다 그 서비스 빌드 잡의 캐시를 읽고, 캐시 빌드가 실패하면 compose 빌드로 다시
func TestE2EBuildReadsEachServiceBuildCache(t *testing.T) {
	var compose struct {
		Services map[string]struct {
			Build any `json:"build"`
		} `json:"services"`
	}
	if err := yaml.Unmarshal([]byte(readRepoFile(t, "infra/compose/docker-compose.yml")), &compose); err != nil {
		t.Fatal(err)
	}
	var built []string
	for name, s := range compose.Services {
		if s.Build != nil {
			built = append(built, name)
		}
	}
	sort.Strings(built)
	if len(built) == 0 {
		t.Fatal("compose 에 빌드하는 서비스 없음")
	}
	e2e := job(t, workflow(t, "ci.yml"), "e2e")
	mustContain(t, "e2e 잡", e2e, "uses: docker/bake-action@", "if: steps.bake.outcome == 'failure'", "docker compose build && exit 0")
	for _, name := range built {
		mustContain(t, "e2e 잡", e2e, name+".cache-from=type=gha,scope="+name+"\n")
	}
}

// 백엔드 Java 기본 형식은 모듈 빌드 전에 한 번 검사
func TestBackendFormatIsCheckedBeforeModuleBuilds(t *testing.T) {
	bom := job(t, workflow(t, "ci.yml"), "build-bom")
	check := strings.Index(bom, "-f backend/pom.xml -N spotless:check")
	install := strings.Index(bom, "mvn -s \"$GITHUB_WORKSPACE/.mvn/ci-settings.xml\" clean install")
	if check < 0 || install < 0 || check > install {
		t.Errorf("build-bom 잡에 모듈 빌드 앞 백엔드 형식 검사가 없음(검사 %d, 빌드 %d)", check, install)
	}
}

// 리포 검사가 읽는 파일은 tools 모듈 밖이라 Go 테스트 결과 캐시가 바뀐 것을 모름
func TestToolsJobRunsTestsWithoutResultCache(t *testing.T) {
	mustContain(t, "tools 잡", job(t, workflow(t, "ci.yml"), "tools"), "go test -count=1 ./...")
}

func TestE2ERetriesStackStart(t *testing.T) {
	mustContain(t, "e2e 잡", job(t, workflow(t, "ci.yml"), "e2e"), "docker compose up -d && exit 0")
}

func TestRolloutFailsWithoutToken(t *testing.T) {
	rollout := job(t, workflow(t, "release.yml"), "rollout")
	mustContain(t, "rollout 잡", rollout, `echo "::error::환경 release 에 ARGOCD_TOKEN 없음`)
	if strings.Contains(rollout, "확인 건너뜀") {
		t.Error("토큰이 없으면 확인을 건너뜀")
	}
}

func TestReleaseStartsOnlyFromCIOrByHand(t *testing.T) {
	lines := strings.SplitAfter(workflow(t, "release.yml"), "\n")
	start := slices.Index(lines, "on:\n")
	if start < 0 {
		t.Fatal("release.yml 에 on: 없음")
	}
	var on strings.Builder
	for _, line := range lines[start+1:] {
		if line != "" && line[0] != ' ' && line[0] != '\n' {
			break
		}
		on.WriteString(line)
	}
	var triggers []string
	for _, m := range trigger.FindAllStringSubmatch(on.String(), -1) {
		triggers = append(triggers, m[1])
	}
	if want := []string{"workflow_call", "workflow_dispatch"}; !slices.Equal(triggers, want) {
		t.Errorf("release.yml 시작 조건 %v, 기대 %v", triggers, want)
	}
}

// 예외 생성식 · 오류 코드 enum 검사
func TestToolsJobChecksErrorCodes(t *testing.T) {
	mustContain(t, "tools 잡", job(t, workflow(t, "ci.yml"), "tools"), "go run ./cmd/error-codes ../backend")
}

// 수동 릴리스는 실행 결론 말고 필수 검사 잡(ci-result · E2E) 결론으로 최신 master 커밋을 고름(릴리스 잡만 실패한 머지를 건너뛰지 않게)
func TestManualReleasePicksCommitByRequiredCheckJobs(t *testing.T) {
	plan := job(t, workflow(t, "release.yml"), "plan")
	mustContain(t, "release.yml plan", plan, `.name == "ci-result"`, `.name == "E2E"`)
	if strings.Contains(plan, "status=success") {
		t.Errorf("release.yml plan 이 아직 실행 결론(status=success)으로 커밋을 고름")
	}
}

// release-plan 이 실패하면 tee 로 가려지지 않게 파이프 실패를 보는 셸
func TestReleaseCheckPlanFailureIsNotMasked(t *testing.T) {
	mustContain(t, "ci.yml release-check", job(t, workflow(t, "ci.yml"), "release-check"), "shell: bash")
}

// 릴리스 · 주간 운영 이미지 스캔은 리포트가 없으면(설치 · DB 받기 실패) 통과로 넘기지 않음
func TestReleaseAndWeeklyScansRequireReport(t *testing.T) {
	mustContain(t, "release.yml build", job(t, workflow(t, "release.yml"), "build"), "require-report: 'true'")
	mustContain(t, "security.yml", workflow(t, "security.yml"), "require-report: 'true'")
	action := readRepoFile(t, ".github/actions/trivy-image-scan/action.yml")
	mustContain(t, "trivy-image-scan", action, "require-report:", "inputs.require-report")
}

// 하루에 GitHub Release(태그 · 제목 <날짜>, 본문은 운영 버전 전부) 하나를 두는 잡이 쓰기 권한으로 배포 뒤에 돌고, CI 가 그 권한을 넘김
func TestReleasePublishesGitHubRelease(t *testing.T) {
	release := job(t, workflow(t, "release.yml"), "github-release")
	mustContain(t, "release.yml github-release", release,
		"needs: [plan, deploy]", "contents: write", "ref: ${{ needs.deploy.outputs.commit }}",
		"go run ./cmd/release-notes", "values-prod.yaml", "TAG_COMMIT: ${{ needs.deploy.outputs.commit }}",
		"group: github-release", "cancel-in-progress: false")
	if strings.Contains(release, "for s in") {
		t.Error("release.yml github-release 가 서비스마다 Release 를 만듦")
	}
	mustContain(t, "ci.yml release", job(t, workflow(t, "ci.yml"), "release"), "contents: write")
}

// 되돌리기는 직접 실행할 때만 시작하고, Hub 이미지의 빌드 커밋을 확인한 뒤 운영 태그를 바꾸고 롤아웃 · 스모크까지 본다
func TestRollbackIsManualAndChecksRollout(t *testing.T) {
	rollback := workflow(t, "rollback.yml")
	for _, want := range []string{
		"workflow_dispatch:", "environment: release", "org.opencontainers.image.revision",
		"go run ./cmd/set-image-tag", "git push -q origin HEAD:master", "go run ./cmd/rollout-check",
	} {
		if !strings.Contains(rollback, want) {
			t.Errorf("rollback.yml 에 %q 없음", want)
		}
	}
	for _, other := range []string{"\n  push:", "\n  pull_request:", "\n  schedule:", "workflow_call"} {
		if strings.Contains(rollback, other) {
			t.Errorf("rollback.yml 이 %q 로도 시작됨", strings.TrimSpace(other))
		}
	}
}

// Hub 쓰기 토큰을 쓰는 빌드 잡은 배포 키와 같은 환경
func TestReleaseBuildUsesReleaseEnvironment(t *testing.T) {
	mustContain(t, "release.yml build", job(t, workflow(t, "release.yml"), "build"), "environment: release",
		"secrets.DOCKERHUB_PUSH_TOKEN")
}

// 되돌리기는 태그 커밋 잡만 차례로, 설정 리포 커밋도 함께
func TestRollbackSerializesOnlyTheTagCommit(t *testing.T) {
	wf := workflow(t, "rollback.yml")
	if strings.Contains(wf, "\nconcurrency:") {
		t.Error("rollback.yml 이 워크플로 전체를 한 묶음으로 잡음(롤아웃 확인 동안 다음 되돌리기가 막힘)")
	}
	mustContain(t, "rollback.yml rollback 잡", job(t, wf, "rollback"), "group: release-rollback", "cancel-in-progress: false",
		`-config-label "$CONFIG"`)
	mustContain(t, "rollback.yml 입력", wf, "config:")
}

// 설정 내기는 직접 실행할 때만 시작하고, 설정 리포 main 최신 커밋으로 config-server 커밋만 바꾼 뒤 설정을 읽는 서비스의 롤아웃 · 스모크까지 본다
func TestConfigReleaseIsManualAndChecksRollout(t *testing.T) {
	cfg := workflow(t, "config-release.yml")
	for _, want := range []string{
		"workflow_dispatch:", "environment: release", "ggeolmuse-config.git refs/heads/main",
		`go run ./cmd/set-image-tag -config-label "$config"`, "git push -q origin HEAD:master", "go run ./cmd/rollout-check",
		"-only config-server,gateway-server,user-service,trade-service,market-data-service,backtest-service",
	} {
		if !strings.Contains(cfg, want) {
			t.Errorf("config-release.yml 에 %q 없음", want)
		}
	}
	for _, other := range []string{"\n  push:", "\n  pull_request:", "\n  schedule:", "workflow_call"} {
		if strings.Contains(cfg, other) {
			t.Errorf("config-release.yml 이 %q 로도 시작됨", strings.TrimSpace(other))
		}
	}
}

// 평일 아침 기동 뒤 master 값 파일의 모든 서비스 태그 · 공개 스모크를 다시 확인(운영 시간 밖에 건너뛴 릴리스 몫)
func TestRolloutRecheckRunsWeekdayMornings(t *testing.T) {
	wf := workflow(t, "rollout-recheck.yml")
	mustContain(t, "rollout-recheck.yml", wf, "\n  schedule:\n", "cron: '40 22 * * 0-4'", "workflow_dispatch:",
		"environment: release", "secrets.ARGOCD_TOKEN", "refs/heads/master",
		"go run ./cmd/rollout-check -values ../infra/k8s/charts/ggeolmuse/values-prod.yaml -argocd")
	if strings.Contains(wf, "-only") {
		t.Error("rollout-recheck.yml 이 일부 서비스만 봄(값 파일 전부를 대조)")
	}
}

// 평일 일봉 수집(07:30) 전에 공급원 셋을 실제로 부르고, 시크릿이 없으면 PR 에서만 건너뜀
func TestSourceCheckRunsBeforeWeekdayCollection(t *testing.T) {
	mustContain(t, "source-check.yml", workflow(t, "source-check.yml"),
		"cron: '10 22 * * 0-4'", "secrets.SEC_USER_AGENT", "secrets.KOREAEXIM_API_KEY",
		"github.event_name == 'pull_request' && '-skip-missing'", "go run ./cmd/source-check")
}

// 운영 terraform 은 PR 말고도 주 1회 master 를 plan 해서 바뀐 것(drift)이 있으면 실패로 알린다
func TestTerraformPlanRunsWeeklyForDrift(t *testing.T) {
	plan := workflow(t, "terraform-plan.yml")
	for _, want := range []string{"\n  schedule:\n", "-detailed-exitcode", "drift"} {
		if !strings.Contains(plan, want) {
			t.Errorf("terraform-plan.yml 에 %q 없음", strings.TrimSpace(want))
		}
	}
}

// 시크릿이 없으면 PR(포크 포함)은 건너뛰고, 주 1회 drift 실행은 감시가 꺼지지 않게 실패
func TestTerraformPlanFailsScheduledRunWithoutSecrets(t *testing.T) {
	script := stepRun(t, workflow(t, "terraform-plan.yml"), "plan", "시크릿 확인")
	for _, c := range []struct {
		event, role string
		ok          bool
		ready       bool
	}{
		{"pull_request", "", true, false},
		{"schedule", "", false, false},
		{"schedule", "arn:aws:iam::000000000000:role/plan", true, true},
	} {
		output := filepath.Join(t.TempDir(), "output")
		cmd := exec.Command("bash", "--noprofile", "--norc", "-e", "-o", "pipefail", "-c", script)
		cmd.Env = append(os.Environ(), "GITHUB_EVENT_NAME="+c.event, "GITHUB_OUTPUT="+output, "ROLE_ARN="+c.role, "TFVARS="+c.role)
		out, err := cmd.CombinedOutput()
		if (err == nil) != c.ok {
			t.Errorf("%s · 역할 %q: 성공 %t, 기대 %t\n%s", c.event, c.role, err == nil, c.ok, out)
		}
		got, _ := os.ReadFile(output)
		if strings.Contains(string(got), "ready=true") != c.ready {
			t.Errorf("%s · 역할 %q: 출력 %q, ready 기대 %t", c.event, c.role, got, c.ready)
		}
	}
}

// plan 요약은 output 만 바뀐 plan 도 "No changes" 로 적지 않음
func TestTerraformPlanSummaryListsOutputChanges(t *testing.T) {
	script := stepRun(t, workflow(t, "terraform-plan.yml"), "plan", "요약")
	mustContain(t, "terraform-plan.yml 요약", script, ".resource_changes[]?", ".output_changes // {}")
}

// 서비스 이미지 빌드(CI · 릴리스)는 받기가 한 번 실패해도 같은 빌드를 한 번 더 함
func TestServiceImageBuildsRetryOnce(t *testing.T) {
	for _, c := range []struct{ file, job string }{{"ci.yml", "build-services"}, {"release.yml", "build"}} {
		body := job(t, workflow(t, c.file), c.job)
		mustContain(t, c.file+" "+c.job, body, "id: image", "continue-on-error: true", "if: steps.image.outcome == 'failure'")
		if strings.Count(body, "uses: docker/build-push-action@") != 2 {
			t.Errorf("%s %s 에 이미지 빌드가 두 번(처음 · 다시) 없음", c.file, c.job)
		}
	}
}

// 직접 실행의 강제 선택이 계획 · 배포 직전 다시 고르기에 -force 로 넘어가고 요약에 적힘
func TestManualReleaseForceReachesBothPlans(t *testing.T) {
	wf := workflow(t, "release.yml")
	mustContain(t, "release.yml 입력", wf, "\n      force:\n", "type: boolean")
	// go 대신 받은 인자를 찍는 함수
	script := "go() { echo \"args: $*\"; }\n" + stepRun(t, wf, "plan", "빌드할 서비스 고르기")
	for force, want := range map[string]bool{"true": true, "false": false, "": false} {
		tmp := t.TempDir()
		cmd := exec.Command("bash", "--noprofile", "--norc", "-e", "-o", "pipefail", "-c", script)
		cmd.Env = append(os.Environ(), "GITHUB_EVENT_NAME=workflow_dispatch", "SHA=5d2e0785c47f", "PICKS=user-service 3.1.0",
			"FORCE="+force, "RUNNER_TEMP="+tmp, "GITHUB_OUTPUT="+filepath.Join(tmp, "out"))
		out, err := cmd.CombinedOutput()
		if err != nil {
			t.Fatalf("FORCE=%q 실행 실패: %v\n%s", force, err, out)
		}
		if got := strings.Contains(string(out), " -force"); got != want {
			t.Errorf("FORCE=%q 에서 -force 넘김 %t, 기대 %t\n%s", force, got, want, out)
		}
	}
	mustContain(t, "release.yml deploy", stepRun(t, wf, "deploy", "운영 태그 커밋"), `-tags "$TAGS" "${force_flag[@]}"`)
	// PR 본문의 강제 체크도 계획 잡 출력으로 배포 직전 다시 고르기에 넘김
	mustContain(t, "release.yml plan 출력", job(t, wf, "plan"), "force: ${{ steps.plan.outputs.force")
	mustContain(t, "release.yml deploy 환경", job(t, wf, "deploy"), "FORCE: ${{ needs.plan.outputs.force }}")

	summary := filepath.Join(t.TempDir(), "summary.md")
	cmd := exec.Command("bash", "--noprofile", "--norc", "-e", "-o", "pipefail", "-c", stepRun(t, wf, "plan", "릴리스 계획 요약"))
	cmd.Env = append(os.Environ(), "GITHUB_EVENT_NAME=workflow_dispatch", "GITHUB_STEP_SUMMARY="+summary, "SHA=5d2e0785c47f", "FORCE=true",
		`SERVICES=["user-service"]`, `TAGS={"user-service":"3.1.0"}`, "HELD=[]", "UNCHANGED=[]")
	if out, err := cmd.CombinedOutput(); err != nil {
		t.Fatalf("요약 실행 실패: %v\n%s", err, out)
	}
	got, err := os.ReadFile(summary)
	if err != nil {
		t.Fatal(err)
	}
	mustContain(t, "강제 요약", string(got), "(수동 실행 · 강제)")
}

// 가짜 gh · go: 받은 인자를 로그에 적고, 그날 Release 가 있으면 본문 · 태그 커밋을 줌
const fakeReleaseTools = `gh() {
  echo "gh $*" >> "$LOG"
  case "$1 $2" in
    "release view") [ -n "$EXISTING" ] && printf '%s' "$EXISTING" || return 1 ;;
    "api repos/o/r/git/ref/tags/"*) echo "$TAGGED" ;;
    "release list") printf '%s\n' "$LISTED" ;;
  esac
}
go() { echo "go $*" >> "$LOG"; echo "본문"; }
`

func runReleaseStep(t *testing.T, step string, env ...string) (string, string) {
	t.Helper()
	tmp := t.TempDir()
	log := filepath.Join(tmp, "log")
	script := fakeReleaseTools + stepRun(t, workflow(t, "release.yml"), "github-release", step)
	cmd := exec.Command("bash", "--noprofile", "--norc", "-e", "-o", "pipefail", "-c", script)
	cmd.Dir = tmp
	if err := os.Mkdir(filepath.Join(tmp, "tools"), 0o755); err != nil {
		t.Fatal(err)
	}
	cmd.Env = append(os.Environ(), append(env, "LOG="+log, "RUNNER_TEMP="+tmp, "GITHUB_REPOSITORY=o/r",
		"GITHUB_STEP_SUMMARY="+filepath.Join(tmp, "summary"), "PR=612", `SERVICES=["frontend-web"]`)...)
	if out, err := cmd.CombinedOutput(); err != nil {
		t.Fatalf("%s 실행 실패: %v\n%s", step, err, out)
	}
	got, _ := os.ReadFile(log)
	return string(got), tmp
}

const builtSha = "c383cbc2e0f4a1b2c3d4e5f60718293a4b5c6d7e"

// 배포 잡이 master 에 올린 태그 커밋
const deployCommit = "4292ccbc9a8b7c6d5e4f3a2b1c0d9e8f7a6b5c4d"

// 그날 첫 릴리스는 날짜 이름으로 만들고, 앞선 본문은 빈 파일로 넘김
func TestReleaseFirstOfDayCreatesDateRelease(t *testing.T) {
	log, _ := runReleaseStep(t, "그날 릴리스 만들기 · 덮어쓰기", "SHA="+builtSha, "TAG_COMMIT="+deployCommit, "EXISTING=", "TAGGED=")
	day := regexp.MustCompile(`gh release create (\d{4}-\d{2}-\d{2}) -R o/r --target ` + deployCommit + ` --title (\d{4}-\d{2}-\d{2}) --notes 본문`)
	m := day.FindStringSubmatch(log)
	if m == nil || m[1] != m[2] {
		t.Fatalf("날짜 이름 Release 를 만들지 않음:\n%s", log)
	}
	mustContain(t, "release-notes 인자", log, "-previous ")
	if strings.Contains(log, "release edit") || strings.Contains(log, "-X PATCH") {
		t.Errorf("첫 릴리스인데 덮어씀:\n%s", log)
	}
}

// 같은 날 다음 릴리스는 앞선 본문을 넘기고 태그를 새 태그 커밋으로 옮김
func TestReleaseSameDayOverwritesRelease(t *testing.T) {
	log, tmp := runReleaseStep(t, "그날 릴리스 만들기 · 덮어쓰기", "SHA="+builtSha, "TAG_COMMIT="+deployCommit, "EXISTING=앞선 본문", "TAGGED=608543b5aaaa")
	mustContain(t, "덮어쓰기", log, "-X PATCH repos/o/r/git/refs/tags/", "-f sha="+deployCommit, "-F force=true", "gh release edit ", "-built "+builtSha)
	if strings.Contains(log, "release create") {
		t.Errorf("같은 날인데 새로 만듦:\n%s", log)
	}
	prev, err := os.ReadFile(filepath.Join(tmp, "previous.md"))
	if err != nil || string(prev) != "앞선 본문" {
		t.Errorf("앞선 본문을 넘기지 않음: %q %v", prev, err)
	}
}

// 같은 릴리스를 다시 실행하면 아무것도 바꾸지 않음
func TestReleaseRerunOfSameBuildDoesNothing(t *testing.T) {
	log, _ := runReleaseStep(t, "그날 릴리스 만들기 · 덮어쓰기", "SHA="+builtSha, "TAG_COMMIT="+deployCommit, "EXISTING=앞선 본문", "TAGGED="+deployCommit)
	if strings.Contains(log, "release create") || strings.Contains(log, "release edit") || strings.Contains(log, "go ") {
		t.Errorf("같은 빌드인데 바꿈:\n%s", log)
	}
}

// 날짜 이름 Release(옛 날짜.순번 포함)를 만든 순으로 최근 다섯만 남기고 나머지는 태그까지 지움, 다른 이름은 그대로
func TestReleaseKeepsLatestFive(t *testing.T) {
	listed := strings.Join([]string{
		"2026-12-12T01:00:00Z 2026-12-12",
		"2026-12-11T16:34:06Z 2026-12-11.4",
		"2026-12-11T16:18:01Z 2026-12-11.3",
		"2026-12-10T09:00:00Z v1.0.0",
		"2026-12-11T15:26:44Z 2026-12-11.2",
		"2026-12-10T02:25:28Z 2026-12-11.1",
		"2026-12-09T02:25:28Z 2026-12-10.3",
		"2026-12-08T02:25:28Z 2026-12-08.1",
	}, "\n")
	log, _ := runReleaseStep(t, "옛 Release 지우기", "LISTED="+listed)
	deleted := regexp.MustCompile(`gh release delete (\S+) -R o/r --cleanup-tag --yes`).FindAllStringSubmatch(log, -1)
	var names []string
	for _, d := range deleted {
		names = append(names, d[1])
	}
	if want := []string{"2026-12-10.3", "2026-12-08.1"}; !slices.Equal(names, want) {
		t.Errorf("지운 것 %v, 기대 %v\n%s", names, want, log)
	}
}

// Hub 태그 정리는 주 1회 · 손으로만 돌고, 운영 값 파일의 태그와 최근 10개를 남기며 토큰은 release 환경에서 받는다
func TestHubPruneKeepsProdAndRecentTags(t *testing.T) {
	wf := workflow(t, "hub-prune.yml")
	mustContain(t, "hub-prune.yml", wf, "schedule:", "workflow_dispatch:", "environment: release",
		"secrets.DOCKERHUB_PRUNE_TOKEN", "go run ./cmd/hub-prune -values ../infra/k8s/charts/ggeolmuse/values-prod.yaml -keep 10")
	for _, other := range []string{"\n  push:", "\n  pull_request:"} {
		if strings.Contains(wf, other) {
			t.Errorf("hub-prune.yml 이 %q 로도 시작됨", strings.TrimSpace(other))
		}
	}
}

// 태그 하나를 지우는 데 약 1.3초라 쌓인 수백 개도 지울 만큼 시간 상한을 둔다(12-20 첫 실행 461개가 10분 상한에 걸림)
func TestHubPruneTimeoutFitsBacklog(t *testing.T) {
	wf := workflow(t, "hub-prune.yml")
	m := regexp.MustCompile(`timeout-minutes: (\d+)`).FindStringSubmatch(wf)
	if m == nil {
		t.Fatal("hub-prune.yml 에 timeout-minutes 가 없음")
	}
	if minutes, _ := strconv.Atoi(m[1]); minutes < 30 {
		t.Errorf("hub-prune.yml 시간 상한 %d분, 30분 미만이라 쌓인 태그를 다 못 지움", minutes)
	}
}
