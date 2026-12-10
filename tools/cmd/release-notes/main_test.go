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

const built1 = "218d1e881118823e5487142e407e790f977c423b"
const built2 = "1116de884ffca17a365eb9b9cb31a2565d4d5054"

func TestNotesListAllServicesAndMarkChanged(t *testing.T) {
	got, err := notes(valuesFile, []string{"chat-service", "frontend-web"}, "603", built1, "musqat/ggeolmuse", "")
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
		"| chat-service | **3.2.0** | 오늘 |\n" +
		"| frontend-web | **3.2.0** | 오늘 |\n" +
		"\n- PR #603 · 빌드 커밋 [218d1e8](https://github.com/musqat/ggeolmuse/commit/218d1e881118823e5487142e407e790f977c423b)\n" +
		"\n<!-- 오늘: {\"changed\":[\"chat-service\",\"frontend-web\"],\"builds\":[{\"pr\":\"603\",\"built\":\"218d1e881118823e5487142e407e790f977c423b\"}]} -->\n"
	if got != want {
		t.Errorf("본문이 다름\n받음:\n%s\n기대:\n%s", got, want)
	}
}

func TestNotesWithoutPRShowOnlyBuiltCommit(t *testing.T) {
	got, err := notes(valuesFile, []string{"chat-service"}, "", built2, "musqat/ggeolmuse", "")
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(got, "\n- 빌드 커밋 [1116de8](https://github.com/musqat/ggeolmuse/commit/1116de884ffca17a365eb9b9cb31a2565d4d5054)\n") {
		t.Errorf("PR 없이 빌드 커밋만 있어야 함: %q", got)
	}
}

func TestNotesRejectChangedServiceMissingFromValues(t *testing.T) {
	if _, err := notes(valuesFile, []string{"chat-service", "nope-service"}, "1", built2, "o/r", ""); err == nil {
		t.Error("값 파일에 없는 서비스를 받아들임")
	}
}

func TestNotesRejectShortBuiltCommit(t *testing.T) {
	if _, err := notes(valuesFile, []string{"chat-service"}, "1", "1116de8", "o/r", ""); err == nil {
		t.Error("40자리가 아닌 빌드 커밋을 받아들임")
	}
}

// 같은 날 두 번째 릴리스는 앞선 본문의 오늘 바뀐 서비스 · 빌드를 이어 받음
func TestNotesMergeTodaysEarlierRelease(t *testing.T) {
	first, err := notes(valuesFile, []string{"chat-service"}, "609", built1, "musqat/ggeolmuse", "")
	if err != nil {
		t.Fatal(err)
	}
	got, err := notes(valuesFile, []string{"backtest-service", "chat-service"}, "610", built2, "musqat/ggeolmuse", first)
	if err != nil {
		t.Fatal(err)
	}
	for _, want := range []string{
		"| backtest-service | **3.1.1** | 오늘 |\n",
		"| chat-service | **3.2.0** | 오늘 |\n",
		"| trade-service | 3.1.1 | |\n",
		"\n- PR #609 · 빌드 커밋 [218d1e8](https://github.com/musqat/ggeolmuse/commit/" + built1 + ")\n" +
			"- PR #610 · 빌드 커밋 [1116de8](https://github.com/musqat/ggeolmuse/commit/" + built2 + ")\n",
		`<!-- 오늘: {"changed":["backtest-service","chat-service"],"builds":[{"pr":"609","built":"` + built1 + `"},{"pr":"610","built":"` + built2 + `"}]} -->`,
	} {
		if !strings.Contains(got, want) {
			t.Errorf("합친 본문에 %q 없음\n%s", want, got)
		}
	}
}

// 같은 빌드를 다시 실행하면 빌드 줄이 겹치지 않음
func TestNotesDoNotRepeatSameBuild(t *testing.T) {
	first, err := notes(valuesFile, []string{"chat-service"}, "609", built1, "o/r", "")
	if err != nil {
		t.Fatal(err)
	}
	again, err := notes(valuesFile, []string{"chat-service"}, "609", built1, "o/r", first)
	if err != nil {
		t.Fatal(err)
	}
	if again != first {
		t.Errorf("같은 빌드를 다시 넣으면 본문이 같아야 함\n받음:\n%s\n기대:\n%s", again, first)
	}
}

// 상태 주석이 없거나 깨진 앞선 본문(옛 이름 Release)은 없는 것으로 봄
func TestNotesIgnorePreviousWithoutState(t *testing.T) {
	for _, previous := range []string{"| 서비스 | 버전 | |\nPR #600", "<!-- 오늘: {깨짐 -->"} {
		got, err := notes(valuesFile, []string{"chat-service"}, "609", built1, "o/r", previous)
		if err != nil {
			t.Fatal(err)
		}
		if strings.Contains(got, "PR #600") || strings.Count(got, "- PR #") != 1 {
			t.Errorf("상태 없는 앞선 본문을 이어 받음: %s", got)
		}
	}
}
