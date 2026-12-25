// log-stack-check 는 렌더한 Loki · Alloy 의 설정을 그 이미지로 검사하고, 로그 규칙을 띄운 Loki 가 빠짐없이 읽는지 · 규칙마다 대응 문서가 있는지 본다(docker 필요)
package main

import (
	"bufio"
	"bytes"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"slices"
	"strings"
	"time"

	corev1 "k8s.io/api/core/v1"
	utilyaml "k8s.io/apimachinery/pkg/util/yaml"
	"sigs.k8s.io/yaml"
)

// 렌더에서 꺼낸 설정 파일의 자리(ConfigMap 이름 · 파일 이름 · /etc/loki 아래 경로)
var lokiFiles = []struct{ configMap, key, path string }{
	{"loki", "config.yaml", "config/config.yaml"},
	{"loki-logs-runtime", "runtime-config.yaml", "runtime-config/runtime-config.yaml"},
	{"loki-log-rules", "log-errors.yaml", "rules/fake/log-errors.yaml"},
}

var alertLine = regexp.MustCompile(`(?m)^\s*-?\s*alert:\s*(\w+)\s*$`)

func main() {
	if len(os.Args) != 4 {
		fmt.Fprintln(os.Stderr, "사용: log-stack-check <렌더한 Loki> <렌더한 Alloy> <대응 문서>")
		os.Exit(2)
	}
	if err := run(os.Args[1], os.Args[2], os.Args[3]); err != nil {
		fmt.Printf("::error::%s\n", err)
		os.Exit(1)
	}
}

func run(lokiPath, alloyPath, runbookPath string) error {
	loki, err := os.ReadFile(lokiPath)
	if err != nil {
		return err
	}
	alloy, err := os.ReadFile(alloyPath)
	if err != nil {
		return err
	}
	runbook, err := os.ReadFile(runbookPath)
	if err != nil {
		return err
	}

	dir, err := os.MkdirTemp("", "log-stack-check")
	if err != nil {
		return err
	}
	defer os.RemoveAll(dir)
	// 컨테이너 사용자도 읽는 폴더
	if err := os.Chmod(dir, 0o755); err != nil {
		return err
	}

	config, err := configFile(alloy, "alloy", "config.alloy")
	if err != nil {
		return err
	}
	if err := write(dir, "config.alloy", config); err != nil {
		return err
	}
	image, err := imageOf(alloy, "grafana/alloy")
	if err != nil {
		return err
	}
	if out, err := exec.Command("docker", "run", "--rm", "-v", dir+":/c:ro", image, "validate", "/c/config.alloy").CombinedOutput(); err != nil {
		return fmt.Errorf("Alloy 설정 검사 실패: %s", bytes.TrimSpace(out))
	}
	fmt.Println("ok    Alloy 설정")

	var rules string
	for _, f := range lokiFiles {
		text, err := configFile(loki, f.configMap, f.key)
		if err != nil {
			return err
		}
		if err := write(dir, f.path, text); err != nil {
			return err
		}
		rules = text
	}
	want := alertNames(rules)
	if len(want) == 0 {
		return errors.New("로그 규칙이 렌더에 없음")
	}
	if image, err = imageOf(loki, "grafana/loki"); err != nil {
		return err
	}
	if err := loads(image, dir, want); err != nil {
		return err
	}
	fmt.Printf("ok    로그 규칙 %d개를 Loki 가 읽음\n", len(want))

	if missing := withoutRunbook(want, string(runbook)); len(missing) > 0 {
		return fmt.Errorf("대응 문서에 제목이 없는 로그 규칙: %s", strings.Join(missing, ", "))
	}
	fmt.Println("ok    로그 규칙의 대응 문서")
	return nil
}

// loads 는 Loki 를 띄워 읽은 규칙 이름이 want 와 같아질 때까지 40초 기다림
func loads(image, dir string, want []string) error {
	out, err := exec.Command("docker", "run", "-d", "-p", "127.0.0.1::3100", "--tmpfs", "/var/loki:mode=1777",
		"-v", dir+":/etc/loki:ro", image, "-config.file=/etc/loki/config/config.yaml").Output()
	if err != nil {
		return fmt.Errorf("Loki 실행 실패: %w", err)
	}
	id := strings.TrimSpace(string(out))
	defer exec.Command("docker", "rm", "-f", id).Run()

	port, err := exec.Command("docker", "port", id, "3100").Output()
	if err != nil {
		return fmt.Errorf("Loki 설정 검사 실패: %s", errorLines(id))
	}
	url := "http://" + strings.Fields(string(port))[0] + "/loki/api/v1/rules"
	client := http.Client{Timeout: 3 * time.Second}
	var got []string
	for range 40 {
		if resp, err := client.Get(url); err == nil {
			body, _ := io.ReadAll(resp.Body)
			resp.Body.Close()
			if got = alertNames(string(body)); slices.Equal(got, want) {
				return nil
			}
		}
		time.Sleep(time.Second)
	}
	return fmt.Errorf("Loki 가 읽은 로그 규칙이 값 파일과 다름(값 파일 %v · 읽음 %v): %s", want, got, errorLines(id))
}

// errorLines 는 컨테이너 로그의 마지막 오류 세 줄
func errorLines(id string) string {
	out, _ := exec.Command("docker", "logs", id).CombinedOutput()
	var lines []string
	for line := range strings.Lines(string(out)) {
		if strings.Contains(line, "level=error") || strings.Contains(line, "failed") {
			lines = append(lines, strings.TrimSpace(line))
		}
	}
	return strings.Join(lines[max(0, len(lines)-3):], " / ")
}

func write(dir, name, text string) error {
	path := filepath.Join(dir, filepath.FromSlash(name))
	if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
		return err
	}
	return os.WriteFile(path, []byte(text), 0o644)
}

// configFile 은 렌더에서 ConfigMap 하나의 파일 내용
func configFile(render []byte, name, key string) (string, error) {
	reader := utilyaml.NewYAMLReader(bufio.NewReader(bytes.NewReader(render)))
	for {
		doc, err := reader.Read()
		if errors.Is(err, io.EOF) {
			return "", fmt.Errorf("렌더에 ConfigMap %s 의 %s 없음", name, key)
		}
		if err != nil {
			return "", err
		}
		var cm corev1.ConfigMap
		if err := yaml.Unmarshal(doc, &cm); err != nil || cm.Kind != "ConfigMap" || cm.Name != name {
			continue
		}
		if text, ok := cm.Data[key]; ok {
			return text, nil
		}
	}
}

// imageOf 는 렌더에서 저장소 이름이 든 첫 이미지
func imageOf(render []byte, repository string) (string, error) {
	match := regexp.MustCompile(`(?m)^\s*-?\s*image:\s*"?([^\s"]*` + regexp.QuoteMeta(repository) + `:[^\s"]+)`).FindSubmatch(render)
	if match == nil {
		return "", fmt.Errorf("렌더에 %s 이미지 없음", repository)
	}
	return string(match[1]), nil
}

// alertNames 는 규칙 글의 알림 이름(가나다순)
func alertNames(rules string) []string {
	var names []string
	for _, m := range alertLine.FindAllStringSubmatch(rules, -1) {
		names = append(names, m[1])
	}
	slices.Sort(names)
	return names
}

// withoutRunbook 은 대응 문서에 자기 제목(### 이름)이 없는 알림
func withoutRunbook(alerts []string, runbook string) []string {
	var missing []string
	for _, name := range alerts {
		if !regexp.MustCompile(`(?m)^### ` + name + `\r?$`).MatchString(runbook) {
			missing = append(missing, name)
		}
	}
	return missing
}
