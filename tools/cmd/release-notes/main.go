// release-notes 는 릴리스 뒤 운영 값 파일의 서비스 버전 전부를 이번에 바뀐 것을 표시한 GitHub Release 본문으로 찍는다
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

func main() {
	changedJSON := flag.String("changed", "", "이번에 낸 서비스(JSON 배열)")
	pr := flag.String("pr", "", "머지한 PR 번호(수동 실행은 비움)")
	built := flag.String("built", "", "빌드한 커밋(40자리)")
	repo := flag.String("repo", "", "owner/name")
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
	body, err := notes(string(text), changed, *pr, *built, *repo)
	if err != nil {
		fail(err)
	}
	fmt.Print(body)
}

// notes 는 서비스 · 버전 표(이번에 바뀐 줄은 굵게)와 PR · 빌드 커밋 줄
func notes(valuesText string, changed []string, pr, built, repo string) (string, error) {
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
	var b strings.Builder
	b.WriteString("| 서비스 | 버전 | |\n|---|---|---|\n")
	for _, svc := range order {
		e, ok := entries[svc]
		if !ok {
			continue
		}
		if slices.Contains(changed, svc) {
			fmt.Fprintf(&b, "| %s | **%s** | 이번 |\n", svc, e.Tag)
		} else {
			fmt.Fprintf(&b, "| %s | %s | |\n", svc, e.Tag)
		}
	}
	b.WriteString("\n")
	if pr != "" {
		fmt.Fprintf(&b, "PR #%s · ", pr)
	}
	fmt.Fprintf(&b, "빌드 커밋 [%s](https://github.com/%s/commit/%s)\n", built[:7], repo, built)
	return b.String(), nil
}

func fail(err error) {
	fmt.Fprintln(os.Stderr, err)
	os.Exit(1)
}
