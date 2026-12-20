// app-metrics 는 렌더한 알림 규칙이 앱 job 에서 읽는 지표 이름 · 레이블이 그 앱의 /actuator/prometheus 출력에 있는지 보고, 없으면 종료 코드 1 로 끝낸다.
//
//	go run ./cmd/app-metrics <규칙 파일> <출력 폴더(job 이름.prom)>
package main

import (
	"fmt"
	"os"
	"path/filepath"
	"regexp"
	"slices"
	"sort"
	"strings"

	"sigs.k8s.io/yaml"
)

var (
	// 레이블 조건이나 범위가 붙은 지표 선택자
	selector = regexp.MustCompile(`([a-zA-Z_:][a-zA-Z0-9_:]*)(?:\{([^}]*)\}|\[)`)
	matcher  = regexp.MustCompile(`([a-zA-Z_][a-zA-Z0-9_]*)\s*(=~|!~|!=|=)\s*"([^"]*)"`)
	// 출력 한 줄의 레이블 이름(값 안의 쉼표 · 따옴표 포함)
	outputLabel = regexp.MustCompile(`([a-zA-Z_][a-zA-Z0-9_]*)="(?:[^"\\]|\\.)*"`)
)

// 대상 상태라 앱 출력에 없는 지표
var targetMetrics = map[string]bool{"up": true}

// 앱이 아니라 쿠버네티스 · 노드 쪽이 내는 지표 이름 앞부분
var infraPrefixes = []string{"kube_", "container_", "node_"}

// 수집 쪽이 붙이는 레이블
var targetLabels = map[string]bool{"job": true, "instance": true}

// 렌더한 PrometheusRule 의 spec(groups 아래 규칙)
type ruleFile struct {
	Groups []struct {
		Rules []struct {
			Alert  string `json:"alert"`
			Record string `json:"record"`
			Expr   string `json:"expr"`
		} `json:"rules"`
	} `json:"groups"`
}

func main() {
	if len(os.Args) != 3 {
		fmt.Fprintln(os.Stderr, "사용: app-metrics <규칙 파일> <출력 폴더>")
		os.Exit(2)
	}
	rulesYAML, err := os.ReadFile(os.Args[1])
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(2)
	}
	files, err := filepath.Glob(filepath.Join(os.Args[2], "*.prom"))
	if err != nil || len(files) == 0 {
		fmt.Fprintln(os.Stderr, "출력 파일(job 이름.prom) 없음:", os.Args[2])
		os.Exit(2)
	}
	outputs := map[string]string{}
	for _, f := range files {
		body, err := os.ReadFile(f)
		if err != nil {
			fmt.Fprintln(os.Stderr, err)
			os.Exit(2)
		}
		outputs[strings.TrimSuffix(filepath.Base(f), ".prom")] = string(body)
	}
	found, checked, err := problems(rulesYAML, outputs)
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
	fmt.Printf("알림 식의 앱 지표 선택자 %d개 모두 출력에 있음\n", checked)
}

// 규칙 순서대로 출력에 없는 지표 · 레이블과 대조한 선택자 수
func problems(rulesYAML []byte, outputs map[string]string) ([]string, int, error) {
	var rf ruleFile
	if err := yaml.Unmarshal(rulesYAML, &rf); err != nil {
		return nil, 0, fmt.Errorf("규칙 파일: %w", err)
	}
	byJob := map[string]map[string]map[string]bool{}
	var allJobs []string
	for job, body := range outputs {
		byJob[job] = families(body)
		allJobs = append(allJobs, job)
	}
	sort.Strings(allJobs)
	var found []string
	checked := 0
	for _, g := range rf.Groups {
		for _, r := range g.Rules {
			name := r.Alert
			if name == "" {
				name = r.Record
			}
			for _, m := range selector.FindAllStringSubmatch(r.Expr, -1) {
				metric := m[1]
				if !appMetric(metric) {
					continue
				}
				jobs, labels := parseMatchers(m[2])
				if len(jobs) == 0 {
					jobs = allJobs
				}
				var scraped []string
				for _, j := range jobs {
					if _, ok := byJob[j]; ok {
						scraped = append(scraped, j)
					}
				}
				if len(scraped) == 0 {
					continue
				}
				checked++
				found = append(found, check(name, metric, labels, scraped, byJob)...)
			}
		}
	}
	if checked == 0 {
		return nil, 0, fmt.Errorf("대조한 앱 지표 선택자 0개(렌더 결과 · 출력 폴더의 job 이름 확인)")
	}
	return found, checked, nil
}

// 앱 출력에서 찾을 지표인지(대상 상태 · 기록 규칙 이름 · 쿠버네티스 지표가 아님)
func appMetric(name string) bool {
	if targetMetrics[name] || strings.Contains(name, ":") {
		return false
	}
	return !slices.ContainsFunc(infraPrefixes, func(p string) bool { return strings.HasPrefix(name, p) })
}

// 지표가 출력에 있는 job 하나라도 있고, 그 job 들 가운데 하나에 레이블마다 있는지
func check(rule, metric string, labels, jobs []string, byJob map[string]map[string]map[string]bool) []string {
	var present []string
	for _, j := range jobs {
		if _, ok := byJob[j][metric]; ok {
			present = append(present, j)
		}
	}
	if len(present) == 0 {
		return []string{fmt.Sprintf("%s: %s 출력에 %s 없음", rule, strings.Join(jobs, " · "), metric)}
	}
	var found []string
	for _, l := range labels {
		has := false
		for _, j := range present {
			if byJob[j][metric][l] {
				has = true
				break
			}
		}
		if !has {
			found = append(found, fmt.Sprintf("%s: %s 출력의 %s 에 레이블 %s 없음", rule, strings.Join(present, " · "), metric, l))
		}
	}
	return found
}

// 선택자의 job 값(= 하나 또는 =~ 의 | 목록)과 수집 쪽 레이블을 뺀 레이블 이름
func parseMatchers(body string) ([]string, []string) {
	var jobs, labels []string
	for _, m := range matcher.FindAllStringSubmatch(body, -1) {
		key, op, value := m[1], m[2], m[3]
		if key == "job" {
			switch op {
			case "=":
				jobs = append(jobs, value)
			case "=~":
				jobs = append(jobs, strings.Split(strings.Trim(value, "()"), "|")...)
			}
			continue
		}
		if !targetLabels[key] {
			labels = append(labels, key)
		}
	}
	sort.Strings(labels)
	return jobs, labels
}

// 출력의 지표 이름마다 붙은 레이블 이름
func families(body string) map[string]map[string]bool {
	out := map[string]map[string]bool{}
	for _, line := range strings.Split(body, "\n") {
		line = strings.TrimSpace(line)
		if line == "" || strings.HasPrefix(line, "#") {
			continue
		}
		name := line
		rest := ""
		if i := strings.IndexAny(line, "{ "); i >= 0 {
			name, rest = line[:i], line[i:]
		}
		if out[name] == nil {
			out[name] = map[string]bool{}
		}
		if strings.HasPrefix(rest, "{") {
			for _, l := range outputLabel.FindAllStringSubmatch(rest, -1) {
				out[name][l[1]] = true
			}
		}
	}
	return out
}
