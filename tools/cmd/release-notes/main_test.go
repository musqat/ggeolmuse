package main

import (
	"strings"
	"testing"
)

const valuesFile = `configServer:
  image:
    tag: "3.1.0"
gatewayServer:
  image:
    tag: "3.1.0"
services:
  userService:
    image:
      tag: "3.1.1"
  tradeService:
    image:
      tag: "3.1.1"
  marketDataService:
    image:
      tag: "3.1.5"
  backtestService:
    image:
      tag: "3.1.1"
  chatService:
    image:
      tag: "3.2.0"
frontend:
  image:
    tag: "3.2.0"
`

func TestNotesListAllServicesAndMarkChanged(t *testing.T) {
	got, err := notes(valuesFile, []string{"chat-service", "frontend-web"}, "603",
		"218d1e881118823e5487142e407e790f977c423b", "musqat/ggeolmuse")
	if err != nil {
		t.Fatal(err)
	}
	want := "| 서비스 | 버전 | |\n|---|---|---|\n" +
		"| config-server | 3.1.0 | |\n" +
		"| gateway-server | 3.1.0 | |\n" +
		"| user-service | 3.1.1 | |\n" +
		"| trade-service | 3.1.1 | |\n" +
		"| market-data-service | 3.1.5 | |\n" +
		"| backtest-service | 3.1.1 | |\n" +
		"| chat-service | **3.2.0** | 이번 |\n" +
		"| frontend-web | **3.2.0** | 이번 |\n" +
		"\nPR #603 · 빌드 커밋 [218d1e8](https://github.com/musqat/ggeolmuse/commit/218d1e881118823e5487142e407e790f977c423b)\n"
	if got != want {
		t.Errorf("본문이 다름\n받음:\n%s\n기대:\n%s", got, want)
	}
}

func TestNotesWithoutPRShowOnlyBuiltCommit(t *testing.T) {
	got, err := notes(valuesFile, []string{"chat-service"}, "", "1116de884ffca17a365eb9b9cb31a2565d4d5054", "musqat/ggeolmuse")
	if err != nil {
		t.Fatal(err)
	}
	if !strings.HasSuffix(got, "\n빌드 커밋 [1116de8](https://github.com/musqat/ggeolmuse/commit/1116de884ffca17a365eb9b9cb31a2565d4d5054)\n") {
		t.Errorf("PR 없이 빌드 커밋만 있어야 함: %q", got)
	}
}

func TestNotesRejectChangedServiceMissingFromValues(t *testing.T) {
	if _, err := notes(valuesFile, []string{"chat-service", "nope-service"}, "1", "1116de884ffca17a365eb9b9cb31a2565d4d5054", "o/r"); err == nil {
		t.Error("값 파일에 없는 서비스를 받아들임")
	}
}

func TestNotesRejectShortBuiltCommit(t *testing.T) {
	if _, err := notes(valuesFile, []string{"chat-service"}, "1", "1116de8", "o/r"); err == nil {
		t.Error("40자리가 아닌 빌드 커밋을 받아들임")
	}
}
