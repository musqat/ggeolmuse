package repocheck

import (
	"os"
	"path"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"testing"
	"unicode"
)

var (
	mdLink    = regexp.MustCompile(`\]\(([^)\s]+)\)`)
	mdHeading = regexp.MustCompile(`^#{1,6}\s+(.+?)\s*#*\s*$`)
	fence     = regexp.MustCompile("^\\s*(```|~~~)")
)

// docs 아래에서 리포에 올리는 경로(.gitignore 의 !docs/ 허용 목록)
func publicDocs(t *testing.T) []string {
	t.Helper()
	var out []string
	for _, line := range strings.Split(readRepoFile(t, ".gitignore"), "\n") {
		if p, ok := strings.CutPrefix(strings.TrimSpace(line), "!docs/"); ok {
			out = append(out, "docs/"+p)
		}
	}
	if len(out) == 0 {
		t.Fatal(".gitignore 에 docs 허용 목록 없음")
	}
	return out
}

// docs 밖의 README 와 공개 문서
func publicMarkdown(t *testing.T, public []string) []string {
	t.Helper()
	isMarkdown := func(name string) bool { return strings.HasSuffix(name, ".md") }
	files := repoFiles(t, ".", func(name string) bool { return name == "README.md" })
	for _, p := range public {
		if strings.HasSuffix(p, "/") {
			files = append(files, repoFiles(t, strings.TrimSuffix(p, "/"), isMarkdown)...)
		} else if isMarkdown(p) {
			files = append(files, p)
		}
	}
	return files
}

func isPublic(public []string, rel string) bool {
	if !strings.HasPrefix(rel, "docs/") {
		return true
	}
	for _, p := range public {
		if rel == p || (strings.HasSuffix(p, "/") && strings.HasPrefix(rel, p)) {
			return true
		}
	}
	return false
}

// GitHub 제목 앵커: 소문자, 글자 · 숫자 · 공백 · - · _ 만 남기고 공백은 -
func anchorOf(heading string) string {
	heading = regexp.MustCompile("`([^`]*)`").ReplaceAllString(heading, "$1")
	heading = regexp.MustCompile(`\[([^\]]*)\]\([^)]*\)`).ReplaceAllString(heading, "$1")
	var b strings.Builder
	for _, r := range strings.ToLower(heading) {
		switch {
		case r == ' ':
			b.WriteRune('-')
		case r == '-' || r == '_' || unicode.IsLetter(r) || unicode.IsNumber(r) || unicode.Is(unicode.Mn, r):
			b.WriteRune(r)
		}
	}
	return b.String()
}

// 문서의 제목 앵커(같은 제목은 -1 · -2)
func anchors(md string) map[string]bool {
	seen := map[string]int{}
	out := map[string]bool{}
	inFence := false
	for _, line := range strings.Split(md, "\n") {
		if fence.MatchString(line) {
			inFence = !inFence
			continue
		}
		m := mdHeading.FindStringSubmatch(line)
		if inFence || m == nil {
			continue
		}
		a := anchorOf(m[1])
		if n := seen[a]; n > 0 {
			out[a+"-"+strconv.Itoa(n)] = true
		} else {
			out[a] = true
		}
		seen[a]++
	}
	return out
}

// 코드 블록 밖의 링크 대상
func links(md string) []string {
	var out []string
	inFence := false
	for _, line := range strings.Split(md, "\n") {
		if fence.MatchString(line) {
			inFence = !inFence
			continue
		}
		if inFence {
			continue
		}
		line = regexp.MustCompile("`[^`]*`").ReplaceAllString(line, "")
		for _, m := range mdLink.FindAllStringSubmatch(line, -1) {
			out = append(out, m[1])
		}
	}
	return out
}

// README · 공개 문서의 상대 링크가 리포에 올라간 파일과 그 제목을 가리킴
func TestPublicDocsLinksResolve(t *testing.T) {
	root := repoRoot(t)
	public := publicDocs(t)
	for _, file := range publicMarkdown(t, public) {
		md := readRepoFile(t, file)
		for _, target := range links(md) {
			if strings.Contains(target, "://") || strings.HasPrefix(target, "mailto:") {
				continue
			}
			ref, frag, _ := strings.Cut(target, "#")
			rel := file
			if ref != "" {
				rel = path.Clean(path.Join(path.Dir(file), ref))
				if strings.HasPrefix(rel, "../") {
					t.Errorf("%s: %s 가 리포 밖을 가리킴", file, target)
					continue
				}
				if !isPublic(public, rel) {
					t.Errorf("%s: %s 가 리포에 올리지 않는 문서를 가리킴", file, target)
					continue
				}
				info, err := os.Stat(filepath.Join(root, filepath.FromSlash(rel)))
				if err != nil {
					t.Errorf("%s: %s 대상 없음", file, target)
					continue
				}
				// 코드 파일의 줄 앵커(#L10)는 보지 않음
				if info.IsDir() || !strings.HasSuffix(rel, ".md") {
					continue
				}
			}
			if frag == "" {
				continue
			}
			if !anchors(readRepoFile(t, rel))[frag] {
				t.Errorf("%s: %s 가 가리키는 제목 없음", file, target)
			}
		}
	}
}

// 설계 결정 목록 표가 편마다 한 줄씩 있음
func TestDesignDecisionIndexListsEveryDecision(t *testing.T) {
	index := readRepoFile(t, "docs/design-decisions/README.md")
	for _, f := range repoFiles(t, "docs/design-decisions", func(name string) bool {
		return regexp.MustCompile(`^\d{4}-.+\.md$`).MatchString(name)
	}) {
		name := path.Base(f)
		if !strings.Contains(index, "]("+name+")") {
			t.Errorf("설계 결정 목록에 %s 없음", name)
		}
	}
}

// 설계 결정마다 제목 바로 아래 기록일 · 상태 줄(대체됨이면 대신한 편)
func TestDesignDecisionHasDateAndStatus(t *testing.T) {
	line := regexp.MustCompile(`^기록 \d{4}-\d{2}-\d{2} · 상태 (채택|대체됨 → \[\d{4}\]\(\d{4}-[^)]+\.md\))$`)
	for _, f := range repoFiles(t, "docs/design-decisions", func(name string) bool {
		return regexp.MustCompile(`^\d{4}-.+\.md$`).MatchString(name)
	}) {
		lines := strings.Split(strings.ReplaceAll(readRepoFile(t, f), "\r\n", "\n"), "\n")
		if len(lines) < 3 || !line.MatchString(lines[2]) {
			t.Errorf("%s 제목 아래 셋째 줄이 '기록 YYYY-MM-DD · 상태 채택' 꼴이 아님", path.Base(f))
		}
	}
}

// 같은 제목은 -1 부터, 코드 블록 안의 # 줄은 제목 아님
func TestAnchorsNumberRepeatsAndSkipFences(t *testing.T) {
	got := anchors("## 확인\n\n```\n# 주석\n```\n\n### 확인\n")
	for _, want := range []string{"확인", "확인-1"} {
		if !got[want] {
			t.Errorf("앵커 %q 없음: %v", want, got)
		}
	}
	if got["주석"] {
		t.Error("코드 블록 안 줄을 제목으로 셈")
	}
	if l := links("[a](x.md)\n```\n[b](y.md)\n```\n`[c](z.md)`\n"); len(l) != 1 || l[0] != "x.md" {
		t.Errorf("links = %v, 기대 [x.md]", l)
	}
}

// 제목 앵커 규칙
func TestAnchorOf(t *testing.T) {
	for heading, want := range map[string]string{
		"부하 테스트에 게이트웨이 서킷이 열려 모두가 503 을 받았다":                            "부하-테스트에-게이트웨이-서킷이-열려-모두가-503-을-받았다",
		"11-22 ~ 11-23 — 운영을 kubeadm 노드 셋으로 넘기고 k3s 를 지움 (#513 ~ #523)": "11-22--11-23--운영을-kubeadm-노드-셋으로-넘기고-k3s-를-지움-513--523",
		"`values-prod.yaml` 의 태그": "values-prodyaml-의-태그",
		"Spring Boot 4.2 · Cloud": "spring-boot-42--cloud",
	} {
		if got := anchorOf(heading); got != want {
			t.Errorf("anchorOf(%q) = %q, 기대 %q", heading, got, want)
		}
	}
}
