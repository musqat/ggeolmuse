// inhibit-check 는 렌더한 AlertmanagerConfig 의 억제 규칙이 가리키는 알림 이름이 규칙 파일에 있는지 본다(이름이 틀리면 억제가 조용히 안 걸림)
package main

import (
	"fmt"
	"os"
	"regexp"
	"slices"
	"strings"

	"sigs.k8s.io/yaml"
)

type matcher struct {
	Name  string `json:"name"`
	Value string `json:"value"`
}

type config struct {
	Spec struct {
		InhibitRules []struct {
			SourceMatch []matcher `json:"sourceMatch"`
			TargetMatch []matcher `json:"targetMatch"`
		} `json:"inhibitRules"`
	} `json:"spec"`
}

var alertLine = regexp.MustCompile(`(?m)^\s*-?\s*alert:\s*"?(\w+)"?\s*$`)

func main() {
	if len(os.Args) < 3 {
		fmt.Fprintln(os.Stderr, "사용: inhibit-check <렌더한 AlertmanagerConfig> <알림 규칙이 든 파일>...")
		os.Exit(2)
	}
	var files []string
	for _, path := range os.Args[1:] {
		text, err := os.ReadFile(path)
		if err != nil {
			fmt.Fprintln(os.Stderr, err)
			os.Exit(2)
		}
		files = append(files, string(text))
	}
	count, found, err := problems(files[0], files[1:]...)
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(2)
	}
	for _, p := range found {
		fmt.Printf("::error::%s\n", p)
	}
	if len(found) > 0 {
		os.Exit(1)
	}
	fmt.Printf("억제 규칙 %d개의 알림 이름 모두 있음\n", count)
}

// problems 는 억제 규칙 수와, 규칙마다 없는 알림 이름 · 원인과 여파에 같이 든 이름
func problems(configYAML string, rules ...string) (int, []string, error) {
	var c config
	if err := yaml.Unmarshal([]byte(configYAML), &c); err != nil {
		return 0, nil, fmt.Errorf("AlertmanagerConfig: %w", err)
	}
	if len(c.Spec.InhibitRules) == 0 {
		return 0, nil, fmt.Errorf("억제 규칙 0개(렌더 결과 확인)")
	}
	known := map[string]bool{}
	for _, text := range rules {
		for _, m := range alertLine.FindAllStringSubmatch(text, -1) {
			known[m[1]] = true
		}
	}
	var found []string
	for i, rule := range c.Spec.InhibitRules {
		source, target := names(rule.SourceMatch), names(rule.TargetMatch)
		if len(source) == 0 || len(target) == 0 {
			found = append(found, fmt.Sprintf("억제 규칙 %d: 원인이나 여파에 alertname 없음", i+1))
		}
		for _, name := range slices.Concat(source, target) {
			if !known[name] {
				found = append(found, fmt.Sprintf("억제 규칙 %d: 알림 %s 가 규칙 파일에 없음", i+1, name))
			}
		}
		for _, name := range target {
			if slices.Contains(source, name) {
				found = append(found, fmt.Sprintf("억제 규칙 %d: 알림 %s 가 원인과 여파에 같이 있음", i+1, name))
			}
		}
	}
	return len(c.Spec.InhibitRules), found, nil
}

// names 는 alertname 조건의 이름(정규식이면 | 로 나눔)
func names(matchers []matcher) []string {
	for _, m := range matchers {
		if m.Name == "alertname" {
			return strings.Split(m.Value, "|")
		}
	}
	return nil
}
