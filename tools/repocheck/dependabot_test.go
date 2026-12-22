package repocheck

import (
	"regexp"
	"strings"
	"testing"
)

// dependabot.yml 에서 한 생태계 항목(다음 "- package-ecosystem:" 앞까지)
func ecosystem(t *testing.T, name string) string {
	t.Helper()
	config := readRepoFile(t, ".github/dependabot.yml")
	head := "- package-ecosystem: " + name + "\n"
	start := strings.Index(config, head)
	if start < 0 {
		t.Fatalf("dependabot.yml 에 %s 항목 없음", name)
	}
	rest := config[start+len(head):]
	if end := strings.Index(rest, "- package-ecosystem:"); end >= 0 {
		rest = rest[:end]
	}
	return rest
}

func TestDependabotBumpsOpenTelemetryTogether(t *testing.T) {
	pip := ecosystem(t, "pip")
	otel := strings.Index(pip, `patterns: ["opentelemetry-*"]`)
	group := strings.Index(pip, "minor-and-patch:")
	if otel < 0 || group < 0 || otel > group {
		t.Errorf("pip 묶음에 opentelemetry-* 묶음이 minor-and-patch 앞에 없음:\n%s", pip)
	}
}

func TestDependabotKeepsBuildImageJDK(t *testing.T) {
	mustContain(t, "dependabot.yml docker", ecosystem(t, "docker"),
		"- dependency-name: maven\n        update-types: [version-update:semver-patch]")
}

// 차트 · kind 의 서드파티 이미지도 Dependabot 이 올림(우리 이미지는 릴리스가 올림)
func TestDependabotBumpsChartImages(t *testing.T) {
	config := readRepoFile(t, ".github/dependabot.yml")
	mustContain(t, "dependabot.yml", config,
		"- package-ecosystem: docker\n    directories: [/infra/k8s/charts/ggeolmuse, /infra/k8s/kind, \"/infra/images/*\"]",
		`- dependency-name: "muscathan/*-service"`)
	if strings.Contains(config, `- dependency-name: "muscathan/*"`) {
		t.Error("dependabot.yml 이 패치 이미지(muscathan/patched-*)도 뺌")
	}
}

// Dependabot 이 읽는 image 키에만 고정 이미지(이름:태그@digest)
func TestChartPinsImagesUnderImageKey(t *testing.T) {
	pinned := regexp.MustCompile(`^\s*(-\s+)?([A-Za-z]+): \S+:\S+@sha256:`)
	for _, path := range []string{
		"infra/k8s/charts/ggeolmuse/values.yaml",
		"infra/k8s/charts/ggeolmuse/values-prod.yaml",
	} {
		for i, line := range strings.Split(readRepoFile(t, path), "\n") {
			if m := pinned.FindStringSubmatch(line); m != nil && m[2] != "image" {
				t.Errorf("%s:%d 의 고정 이미지가 image 키 아님: %s", path, i+1, strings.TrimSpace(line))
			}
		}
	}
}
