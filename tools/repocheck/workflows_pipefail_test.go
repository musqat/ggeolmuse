package repocheck

import (
	"cmp"
	"os"
	"path/filepath"
	"regexp"
	"slices"
	"strings"
	"testing"

	"sigs.k8s.io/yaml"
)

// 파이프 하나(|| 는 제외)
var shellPipe = regexp.MustCompile(`(^|[^|])\|([^|]|$)`)

// run 의 줄(역슬래시로 이은 줄은 한 줄로)
func runLines(run string) []string {
	return strings.Split(strings.ReplaceAll(run, "\\\n", " "), "\n")
}

// 파이프 앞이 검사 도구 · 차트 렌더인 줄
func toolPipe(line string) bool {
	i := shellPipe.FindStringIndex(line)
	if i == nil {
		return false
	}
	left := line[:i[0]+1]
	return strings.Contains(left, "go run") || strings.Contains(left, "helm template")
}

// 검사 도구 · 차트 렌더의 출력을 파이프로 넘기는지(grep -q 는 pipesToGrepQuiet 가 봄)
func pipesToolOutput(run string) bool {
	if strings.Contains(run, "go run") && strings.Contains(run, "} | tee") {
		return true
	}
	return slices.ContainsFunc(runLines(run), func(line string) bool {
		return toolPipe(line) && !strings.Contains(line, "grep -q")
	})
}

// 검사 도구 · 차트 렌더의 출력을 grep -q 로 바로 넘기는지(첫 일치에서 끝나 pipefail 이면 앞 명령이 SIGPIPE 로 실패)
func pipesToGrepQuiet(run string) bool {
	return slices.ContainsFunc(runLines(run), func(line string) bool {
		return toolPipe(line) && strings.Contains(line, "grep -q")
	})
}

// 워크플로 · 잡의 defaults.run.shell
func defaultShell(m map[string]any) string {
	defaults, _ := m["defaults"].(map[string]any)
	run, _ := defaults["run"].(map[string]any)
	shell, _ := run["shell"].(string)
	return shell
}

func TestPipedToolFailuresFailTheStep(t *testing.T) {
	files, err := filepath.Glob(filepath.Join(repoRoot(t), ".github", "workflows", "*.yml"))
	if err != nil || len(files) == 0 {
		t.Fatalf("워크플로 파일 없음: %v", err)
	}
	for _, file := range files {
		raw, err := os.ReadFile(file)
		if err != nil {
			t.Fatal(err)
		}
		var wf map[string]any
		if err := yaml.Unmarshal(raw, &wf); err != nil {
			t.Fatalf("%s: %v", file, err)
		}
		jobs, _ := wf["jobs"].(map[string]any)
		for jobName, value := range jobs {
			job, _ := value.(map[string]any)
			steps, _ := job["steps"].([]any)
			for _, value := range steps {
				step, _ := value.(map[string]any)
				run, _ := step["run"].(string)
				if pipesToGrepQuiet(run) {
					t.Errorf("%s %s %q: 도구 출력을 grep -q 로 바로 넘김(변수에 받은 뒤 찾기)", filepath.Base(file), jobName, step["name"])
				}
				if !pipesToolOutput(run) {
					continue
				}
				shell, _ := step["shell"].(string)
				shell = cmp.Or(shell, defaultShell(job), defaultShell(wf))
				if shell != "bash" && !strings.Contains(run, "pipefail") && !strings.Contains(run, "PIPESTATUS") {
					t.Errorf("%s %s %q: 파이프 앞 도구의 실패가 묻힘(shell: bash 가 아님)", filepath.Base(file), jobName, step["name"])
				}
			}
		}
	}
}
