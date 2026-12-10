// release-notes 는 릴리스 뒤 운영 값 파일의 서비스 버전 전부를 그날 바뀐 것을 표시한 GitHub Release 본문으로 찍는다(그날 앞선 본문을 이어 받음)
package main

import (
	"encoding/json"
	"flag"
	"fmt"
	"os"
	"regexp"
	"slices"
	"strings"

	"github.com/musqat/ggeolmuse/tools/internal/values"
)

// 표의 서비스 순서
var order = []string{"config-server", "gateway-server", "user-service", "trade-service", "market-data-service", "backtest-service", "chat-service", "frontend-web"}

var fullCommit = regexp.MustCompile(`^[0-9a-f]{40}$`)

// 본문 끝의 그날 상태 주석
var stateComment = regexp.MustCompile(`<!-- 오늘: (\{.*\}) -->`)

// 그날 바뀐 서비스와 빌드(PR · 커밋)
type today struct {
	Changed []string `json:"changed"`
	Builds  []build  `json:"builds"`
}

type build struct {
	PR    string `json:"pr"`
	Built string `json:"built"`
}

func main() {
	changedJSON := flag.String("changed", "", "이번에 낸 서비스(JSON 배열)")
	pr := flag.String("pr", "", "머지한 PR 번호(수동 실행은 비움)")
	built := flag.String("built", "", "빌드한 커밋(40자리)")
	repo := flag.String("repo", "", "owner/name")
	previousFile := flag.String("previous", "", "그날 앞선 Release 본문 파일(없으면 비움)")
	flag.Parse()
	if flag.NArg() != 1 || *repo == "" {
		fmt.Fprintln(os.Stderr, "사용: release-notes -changed '[\"chat-service\"]' -built <커밋> -repo owner/name [-pr 번호] <values-prod.yaml>")
		os.Exit(2)
	}
	var changed []string
	if err := json.Unmarshal([]byte(*changedJSON), &changed); err != nil {
		fail(fmt.Errorf("-changed 는 JSON 배열: %w", err))
	}
	text, err := os.ReadFile(flag.Arg(0))
	if err != nil {
		fail(err)
	}
	previous := ""
	if *previousFile != "" {
		raw, err := os.ReadFile(*previousFile)
		if err != nil {
			fail(err)
		}
		previous = string(raw)
	}
	body, err := notes(string(text), changed, *pr, *built, *repo, previous)
	if err != nil {
		fail(err)
	}
	fmt.Print(body)
}

// notes 는 서비스 · 버전 표(그날 바뀐 줄은 굵게)와 그날 빌드마다 PR · 빌드 커밋 줄, 끝에 다음 릴리스가 읽을 상태 주석
func notes(valuesText string, changed []string, pr, built, repo, previous string) (string, error) {
	if !fullCommit.MatchString(built) {
		return "", fmt.Errorf("빌드 커밋은 40자리: %q", built)
	}
	entries, err := values.Find(valuesText)
	if err != nil {
		return "", err
	}
	for _, svc := range changed {
		if _, ok := entries[svc]; !ok {
			return "", fmt.Errorf("값 파일에 없는 서비스: %s", svc)
		}
	}
	day := earlier(previous)
	for _, svc := range changed {
		if !slices.Contains(day.Changed, svc) {
			day.Changed = append(day.Changed, svc)
		}
	}
	slices.SortFunc(day.Changed, func(a, b string) int { return slices.Index(order, a) - slices.Index(order, b) })
	if !slices.Contains(day.Builds, build{PR: pr, Built: built}) {
		day.Builds = append(day.Builds, build{PR: pr, Built: built})
	}
	var b strings.Builder
	b.WriteString("| 서비스 | 버전 | |\n|---|---|---|\n")
	for _, svc := range order {
		e, ok := entries[svc]
		if !ok {
			continue
		}
		if slices.Contains(day.Changed, svc) {
			fmt.Fprintf(&b, "| %s | **%s** | 오늘 |\n", svc, e.Tag)
		} else {
			fmt.Fprintf(&b, "| %s | %s | |\n", svc, e.Tag)
		}
	}
	b.WriteString("\n")
	for _, bd := range day.Builds {
		b.WriteString("- ")
		if bd.PR != "" {
			fmt.Fprintf(&b, "PR #%s · ", bd.PR)
		}
		fmt.Fprintf(&b, "빌드 커밋 [%s](https://github.com/%s/commit/%s)\n", bd.Built[:7], repo, bd.Built)
	}
	state, err := json.Marshal(day)
	if err != nil {
		return "", err
	}
	fmt.Fprintf(&b, "\n<!-- 오늘: %s -->\n", state)
	return b.String(), nil
}

// earlier 는 그날 앞선 본문의 상태(주석이 없거나 깨졌거나 커밋이 40자리가 아니면 빈 상태)
func earlier(previous string) today {
	m := stateComment.FindStringSubmatch(previous)
	if m == nil {
		return today{}
	}
	var day today
	if err := json.Unmarshal([]byte(m[1]), &day); err != nil {
		return today{}
	}
	for _, bd := range day.Builds {
		if !fullCommit.MatchString(bd.Built) {
			return today{}
		}
	}
	return day
}

func fail(err error) {
	fmt.Fprintln(os.Stderr, err)
	os.Exit(1)
}
