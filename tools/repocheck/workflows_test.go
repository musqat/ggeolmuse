package repocheck

import (
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"slices"
	"strings"
	"testing"

	"sigs.k8s.io/yaml"
)

var (
	cacheSave  = regexp.MustCompile(`- name: [^\n]*\n(?:\s+id: [^\n]*\n)?\s+if: ([^\n]*)\n\s+uses: actions/cache/save@`)
	cacheTo    = regexp.MustCompile(`cache-to: ([^\n]*)`)
	cacheWrite = regexp.MustCompile(`cache-write: ([^\n]*)`)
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
	// 빌드 캐시는 cache-write 를 준 잡만 저장하고 그 값은 push 일 때만 true
	tos := cacheTo.FindAllStringSubmatch(readRepoFile(t, appImageAction), -1)
	if len(tos) == 0 {
		t.Error("빌드 캐시 저장(cache-to) 없음")
	}
	for _, to := range tos {
		if !strings.Contains(to[1], "inputs.cache-write == 'true'") {
			t.Errorf("cache-write 없이 빌드 캐시를 저장함: %s", to[1])
		}
	}
	for _, m := range cacheWrite.FindAllStringSubmatch(ci, -1) {
		if m[1] != "${{ github.event_name == 'push' }}" {
			t.Errorf("push 가 아니어도 빌드 캐시를 저장함: %s", m[1])
		}
	}
}

// 시크릿이 없으면 PR(포크 포함)은 건너뛰고, 주 1회 · 직접 실행은 drift 감시가 꺼지지 않게 실패
func TestTerraformPlanFailsDriftRunWithoutSecrets(t *testing.T) {
	script := stepRun(t, workflow(t, "terraform-plan.yml"), "plan", "시크릿 확인")
	for _, c := range []struct {
		event, role string
		ok          bool
		ready       bool
	}{
		{"pull_request", "", true, false},
		{"schedule", "", false, false},
		{"workflow_dispatch", "", false, false},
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
