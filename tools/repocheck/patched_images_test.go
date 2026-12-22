package repocheck

import (
	"path"
	"regexp"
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

// 공식 이미지 하나에서 시작해 태그를 읽을 수 있고, 올리기 전에 돌릴 동작 확인이 있음
func TestPatchedImagesHaveTagAndSmokeTest(t *testing.T) {
	from := regexp.MustCompile(`(?m)^FROM [^:\s]+:[^@\s]+@sha256:[0-9a-f]{64}$`)
	for _, name := range patchedImages(t) {
		dir := "infra/images/" + name
		if got := len(from.FindAllString(readRepoFile(t, dir+"/Dockerfile"), -1)); got != 1 {
			t.Errorf("%s: 태그와 digest 로 고정한 FROM %d", dir, got)
		}
		mustContain(t, dir+"/smoke.sh", readRepoFile(t, dir+"/smoke.sh"), "set -eu\n")
	}
}

// 운영 차트는 패치판만 씀
func TestChartUsesPatchedImages(t *testing.T) {
	values := readRepoFile(t, "infra/k8s/charts/ggeolmuse/values.yaml")
	from := regexp.MustCompile(`(?m)^FROM ([^:\s]+):`)
	for _, name := range patchedImages(t) {
		mustContain(t, "values.yaml", values, "image: muscathan/patched-"+name+":")
		upstream := from.FindStringSubmatch(readRepoFile(t, "infra/images/"+name+"/Dockerfile"))[1]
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
		"PATCH_DATE=", "fail-severity: CRITICAL,HIGH", "require-report: 'true'", "--read-only", "--cap-drop ALL", "/smoke.sh")
}
