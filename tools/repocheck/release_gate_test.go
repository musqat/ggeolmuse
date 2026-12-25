package repocheck

import (
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"testing"
)

// 가짜 gh · git: 코드 해시 T 의 표식이 붙은 PR 실행 7 과 그 실행의 통과한 필수 검사 수를 줌
const fakeGateTools = `git() { echo T; }
gh() {
  [ -z "$FAIL" ] || return 1
  case "$2" in
    *"artifacts?name=tested-T&"*) [ -z "$MARKED" ] || case "$4" in *"\"$MARKED\""*) echo 7 ;; esac ;;
    *"runs/7/jobs"*) echo "$PASSED" ;;
  esac
}
`

// 머지한 코드가 PR 의 필수 검사 둘을 통과한 코드와 같을 때만 검사를 기다리지 않고 릴리스
func TestReleaseSkipsWaitOnlyForTestedCode(t *testing.T) {
	script := fakeGateTools + stepRun(t, workflow(t, "ci.yml"), "release-check", "PR 에서 통과한 코드인지")
	for _, c := range []struct{ name, pr, marked, passed, fail, want string }{
		{"같은 코드 · 둘 다 통과", "abc", "abc", "2", "", "true"},
		{"E2E 를 건너뛴 PR", "abc", "abc", "1", "", "false"},
		{"표식 없음(그사이 master 가 바뀜)", "abc", "", "2", "", "false"},
		{"다른 커밋의 표식", "abc", "def", "2", "", "false"},
		{"PR 없는 커밋", "", "", "2", "", "false"},
		{"GitHub API 실패", "abc", "abc", "2", "1", "false"},
	} {
		t.Run(c.name, func(t *testing.T) {
			tmp := t.TempDir()
			output := filepath.Join(tmp, "output")
			cmd := exec.Command("bash", "--noprofile", "--norc", "-e", "-o", "pipefail", "-c", script)
			cmd.Env = append(os.Environ(), "HEAD_SHA="+c.pr, "GITHUB_OUTPUT="+filepath.ToSlash(output), "GITHUB_REPOSITORY=o/r",
				"MARKED="+c.marked, "PASSED="+c.passed, "FAIL="+c.fail)
			if out, err := cmd.CombinedOutput(); err != nil {
				t.Fatalf("실행 실패: %v\n%s", err, out)
			}
			got, _ := os.ReadFile(output)
			if strings.TrimSpace(string(got)) != "tested="+c.want {
				t.Errorf("출력 %q, 기대 tested=%s", got, c.want)
			}
		})
	}
}

// 두 릴리스 잡은 tested 값으로 갈려 한 머지에 하나만 돎
func TestReleaseJobsAreExclusive(t *testing.T) {
	ci := workflow(t, "ci.yml")
	mustContain(t, "release-tested 잡", job(t, ci, "release-tested"), "needs: release-check\n", "needs.release-check.outputs.tested == 'true'")
	mustContain(t, "release 잡", job(t, ci, "release"), "needs.release-check.outputs.tested != 'true'")
}
