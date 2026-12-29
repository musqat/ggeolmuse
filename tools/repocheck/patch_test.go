package repocheck

import (
	"regexp"
	"strings"
	"testing"
)

var (
	stageHead   = regexp.MustCompile(`(?m)^FROM\s`)
	fullUpgrade = regexp.MustCompile(`(?m)^RUN (?:apk upgrade|apt-get update \\\n\s+&& apt-get upgrade -y)`)
	buildStep   = regexp.MustCompile(`(?m)^ +(?:- )?uses: docker/build-push-action@`)
)

const (
	appImageAction = ".github/actions/app-image/action.yml"
	patchDateArg   = "PATCH_DATE=${{ steps.build.outputs.date }}"
)

// Dockerfile 의 마지막 스테이지(런타임)
func runtimeStage(dockerfile string) string {
	heads := stageHead.FindAllStringIndex(dockerfile, -1)
	if len(heads) == 0 {
		return ""
	}
	return dockerfile[heads[len(heads)-1][0]:]
}

// 런타임에 패키지 관리자가 없어(busybox) 실행 파일을 다시 빌드하는 이미지
const rebuiltImage = "infra/images/kafka-exporter/Dockerfile"

func TestRebuiltImageTakesNewLibrariesAfterPatchDate(t *testing.T) {
	dockerfile := readRepoFile(t, rebuiltImage)
	arg, get := strings.Index(dockerfile, "\nARG PATCH_DATE\n"), strings.Index(dockerfile, "@latest")
	if arg < 0 || get < arg {
		t.Errorf("%s: 라이브러리 올리기 앞에 ARG PATCH_DATE 없음(빌드 캐시가 옛 라이브러리를 씀)", rebuiltImage)
	}
}

func TestRuntimeStagesUpgradeAllPackagesAfterPatchDate(t *testing.T) {
	for _, path := range repoFiles(t, ".", func(name string) bool { return name == "Dockerfile" }) {
		if path == rebuiltImage {
			continue
		}
		stage := runtimeStage(readRepoFile(t, path))
		arg := strings.Index(stage, "\nARG PATCH_DATE\n")
		upgrade := fullUpgrade.FindStringIndex(stage)
		switch {
		case upgrade == nil:
			t.Errorf("%s: 런타임 스테이지에 패키지 전체 올리기 없음", path)
		case arg < 0 || arg > upgrade[0]:
			t.Errorf("%s: 패키지 올리기 앞에 ARG PATCH_DATE 없음(빌드 캐시가 옛 패치 레이어를 씀)", path)
		}
	}
}

func TestImageBuildsPassPatchDate(t *testing.T) {
	for file, jobs := range map[string][]string{
		"ci.yml":      {"build-services", "build-frontend", "build-chat"},
		"release.yml": {"build"},
	} {
		wf := workflow(t, file)
		if buildStep.MatchString(wf) {
			t.Errorf("%s: app-image 액션 밖에서 이미지를 빌드함", file)
		}
		for _, name := range jobs {
			mustContain(t, file+" "+name, job(t, wf, name), "uses: ./.github/actions/app-image\n")
		}
	}
	action := readRepoFile(t, appImageAction)
	if builds, args := len(buildStep.FindAllString(action, -1)), strings.Count(action, patchDateArg); builds == 0 || builds != args {
		t.Errorf("app-image: 이미지 빌드 %d · 패치 날짜를 넘긴 빌드 %d", builds, args)
	}
}
