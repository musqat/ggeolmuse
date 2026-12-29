package repocheck

import (
	"path"
	"regexp"
	"slices"
	"strings"
	"testing"
)

// infra/images 의 폴더 이름
func patchedImages(t *testing.T) []string {
	t.Helper()
	var names []string
	for _, file := range repoFiles(t, "infra/images", func(name string) bool { return name == "Dockerfile" }) {
		names = append(names, path.Base(path.Dir(file)))
	}
	if len(names) == 0 {
		t.Fatal("infra/images 에 Dockerfile 없음")
	}
	return names
}

// Dockerfile 의 FROM 줄(마지막이 공식 이미지, 앞은 빌드 단계)
func fromLines(t *testing.T, name string) []string {
	t.Helper()
	lines := regexp.MustCompile(`(?m)^FROM .*$`).FindAllString(readRepoFile(t, "infra/images/"+name+"/Dockerfile"), -1)
	if len(lines) == 0 {
		t.Fatalf("infra/images/%s/Dockerfile 에 FROM 없음", name)
	}
	return lines
}

// 받는 이미지는 모두 태그와 digest 로 고정하고, 올리기 전에 돌릴 동작 확인이 있음
func TestPatchedImagesHaveTagAndSmokeTest(t *testing.T) {
	from := regexp.MustCompile(`^FROM [^:\s]+:[^@\s]+@sha256:[0-9a-f]{64}( AS \S+)?$`)
	for _, name := range patchedImages(t) {
		dir := "infra/images/" + name
		for _, line := range fromLines(t, name) {
			if !from.MatchString(line) {
				t.Errorf("%s: 태그와 digest 로 고정하지 않은 %s", dir, line)
			}
		}
		mustContain(t, dir+"/smoke.sh", readRepoFile(t, dir+"/smoke.sh"), "set -eu\n")
	}
}

// 아직 Docker Hub 에 올리지 않아 차트가 공식 이미지를 쓰는 패치판
var unpublishedImages = []string{"kafka-exporter"}

// 운영 차트는 패치판만 씀
func TestChartUsesPatchedImages(t *testing.T) {
	values := readRepoFile(t, "infra/k8s/charts/ggeolmuse/values.yaml")
	for _, name := range patchedImages(t) {
		if slices.Contains(unpublishedImages, name) {
			continue
		}
		mustContain(t, "values.yaml", values, "image: muscathan/patched-"+name+":")
		lines := fromLines(t, name)
		upstream, _, _ := strings.Cut(strings.TrimPrefix(lines[len(lines)-1], "FROM "), ":")
		if strings.Contains(values, "image: "+upstream+":") {
			t.Errorf("values.yaml 이 패치하지 않은 %s 를 씀", upstream)
		}
	}
}

// 매주 새로 보고, 고친 버전이 나온 HIGH 까지 없고 동작을 확인한 이미지만 올림
func TestPatchedImagesAreCheckedBeforePush(t *testing.T) {
	wf := workflow(t, "patched-images.yml")
	mustContain(t, "patched-images.yml", wf, "schedule:", "infra/images/*/Dockerfile")

	publish := job(t, wf, "publish")
	mustContain(t, "patched-images.yml publish", publish,
		"github.ref == 'refs/heads/master'", "environment: release", "secrets.DOCKERHUB_PUSH_TOKEN")
	build := strings.Index(publish, "uses: ./.github/actions/patched-image\n")
	push := strings.Index(publish, "docker push")
	if build < 0 || push < build {
		t.Error("patched-images.yml publish 가 빌드 · 검사 앞에서 올림")
	}
	if check := job(t, wf, "check"); strings.Contains(check, "docker push") || strings.Contains(check, "PUSH_TOKEN") {
		t.Error("patched-images.yml check 가 PR 에서 올림")
	}

	mustContain(t, "patched-image", readRepoFile(t, ".github/actions/patched-image/action.yml"),
		"PATCH_DATE=", "VERSION=", "fail-severity: CRITICAL,HIGH", "require-report: 'true'", "--read-only", "--cap-drop ALL", "/smoke.sh")
}
