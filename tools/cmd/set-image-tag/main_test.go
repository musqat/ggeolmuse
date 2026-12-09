package main

import (
	"strings"
	"testing"

	"github.com/musqat/ggeolmuse/tools/internal/release"
)

const valuesText = "frontend:\n  image:\n    tag: \"1.7.0\"\nservices:\n  userService:\n    image:\n      tag: \"aaaaaaa\"\n  backtestService:\n    image:\n      tag: \"1.7.0\"\n"

func TestApplyTags(t *testing.T) {
	text, subject, err := applyTags(valuesText, []string{"backtest-service", "frontend-web"},
		map[string]string{"backtest-service": "1.8.0", "frontend-web": "0123456", "user-service": "1.9.0"}, "0123456789abcdef")
	if err != nil {
		t.Fatal(err)
	}
	for _, want := range []string{"frontend:\n  image:\n    tag: \"0123456\"", "backtestService:\n    image:\n      tag: \"1.8.0\"", "userService:\n    image:\n      tag: \"aaaaaaa\""} {
		if !strings.Contains(text, want) {
			t.Fatalf("값 파일에 %q 없음:\n%s", want, text)
		}
	}
	if subject != "chore(release): backtest-service 1.8.0 · frontend-web (0123456)" {
		t.Fatalf("제목 %q", subject)
	}
}

// built 는 16진수 7 ~ 40자리 커밋만
func TestApplyTagsBadBuilt(t *testing.T) {
	tags := map[string]string{"frontend-web": "0123456"}
	for _, built := range []string{"", "012345", "origin/master", "0123456G"} {
		_, _, err := applyTags(valuesText, []string{"frontend-web"}, tags, built)
		if err == nil || !strings.Contains(err.Error(), "-built") {
			t.Fatalf("%q: 오류 %v, 기대에 -built", built, err)
		}
	}
}

func TestApplyTagsMissingTag(t *testing.T) {
	_, _, err := applyTags(valuesText, []string{"user-service"}, map[string]string{"frontend-web": "0123456"}, "0123456789")
	if err == nil || !strings.Contains(err.Error(), "user-service 태그 없음") {
		t.Fatalf("오류 %v", err)
	}
}

// 설정 리포 커밋을 받으면 config-server 의 gitLabel 줄도 바꿈
func TestApplyTagsConfigLabel(t *testing.T) {
	const sha = "6f28852d0123456789abcdef0123456789abcdef"
	text, _, err := applyTagsWithConfig(valuesText+"configServer:\n  gitLabel: main\n", []string{"frontend-web"},
		map[string]string{"frontend-web": "0123456"}, "0123456789", sha)
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(text, "configServer:\n  gitLabel: "+sha) {
		t.Fatalf("gitLabel 안 바뀜:\n%s", text)
	}
	text, _, err = applyTagsWithConfig(valuesText+"configServer:\n  gitLabel: main\n", []string{"frontend-web"},
		map[string]string{"frontend-web": "0123456"}, "0123456789", "")
	if err != nil || !strings.Contains(text, "gitLabel: main") {
		t.Fatalf("빈 커밋이면 그대로여야 함: %v\n%s", err, text)
	}
}

// 설정만 낼 때는 gitLabel 줄만 바꾸고, 제목은 릴리스 봇 커밋(chore(release) ... (빌드 커밋))으로 읽히지 않는 모양
func TestApplyConfigOnly(t *testing.T) {
	const sha = "b29600a2203d0a35aa0718b7eb33fe323a30d604"
	text, subject, err := applyConfigOnly(valuesText+"configServer:\n  gitLabel: main\n", sha)
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(text, "configServer:\n  gitLabel: "+sha) || !strings.Contains(text, "backtestService:\n    image:\n      tag: \"1.7.0\"") {
		t.Fatalf("gitLabel 만 바뀌어야 함:\n%s", text)
	}
	if subject != "chore(config): 설정 리포 b29600a" {
		t.Fatalf("제목 %q", subject)
	}
	if _, ok := release.BuiltCommit(subject); ok {
		t.Fatalf("설정만 낸 제목이 릴리스 봇 커밋으로 읽힘: %q", subject)
	}
	if _, _, err := applyConfigOnly(valuesText+"configServer:\n  gitLabel: main\n", "main"); err == nil {
		t.Fatal("40자리 커밋이 아닌 값을 받아들임")
	}
}
