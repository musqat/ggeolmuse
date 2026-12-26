package repocheck

import (
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"testing"
)

// 가짜 gh · git: 코드 해시 T 의 표식이 붙은 PR 실행 7 과, 물어본 잡 가운데 그 실행에서 통과하지 않은 수를 줌
const fakeGateTools = `git() { echo T; }
gh() {
  [ -z "$FAIL" ] || return 1
  case "$2" in
    *"artifacts?name=tested-T&"*) [ -z "$MARKED" ] || case "$4" in *"\"$MARKED\""*) echo 7 ;; esac ;;
    *"runs/7/jobs"*)
      missing=0
      for name in ci-result E2E "build-services (user-service)" build-frontend; do
        case "$4" in *"\"$name\""*) case "$PASSED" in *"|$name|"*) ;; *) missing=$((missing + 1)) ;; esac ;; esac
      done
      echo "$missing" ;;
  esac
}
`

// 머지한 코드가 PR 의 필수 검사 둘과 릴리스할 서비스의 빌드를 통과한 코드와 같을 때만 검사를 기다리지 않고 릴리스
func TestReleaseSkipsWaitOnlyForTestedCode(t *testing.T) {
	script := fakeGateTools + stepRun(t, workflow(t, "ci.yml"), "release-check", "PR 에서 통과한 코드인지")
	const all = "|ci-result|E2E|build-services (user-service)|build-frontend|"
	for _, c := range []struct{ name, pr, marked, passed, fail, want string }{
		{"같은 코드 · 모두 통과", "abc", "abc", all, "", "true"},
		{"E2E 를 건너뛴 PR", "abc", "abc", "|ci-result|build-services (user-service)|build-frontend|", "", "false"},
		{"PR 에서 빌드하지 않은 서비스를 릴리스", "abc", "abc", "|ci-result|E2E|build-frontend|", "", "false"},
		{"표식 없음(그사이 master 가 바뀜)", "abc", "", all, "", "false"},
		{"다른 커밋의 표식", "abc", "def", all, "", "false"},
		{"PR 없는 커밋", "", "", all, "", "false"},
		{"GitHub API 실패", "abc", "abc", all, "1", "false"},
	} {
		t.Run(c.name, func(t *testing.T) {
			tmp := t.TempDir()
			output := filepath.Join(tmp, "output")
			cmd := exec.Command("bash", "--noprofile", "--norc", "-e", "-o", "pipefail", "-c", script)
			cmd.Env = append(os.Environ(), "HEAD_SHA="+c.pr, "GITHUB_OUTPUT="+filepath.ToSlash(output), "GITHUB_REPOSITORY=o/r",
				"MARKED="+c.marked, "PASSED="+c.passed, "FAIL="+c.fail,
				`JOBS=["build-services (user-service)","build-frontend"]`)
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
