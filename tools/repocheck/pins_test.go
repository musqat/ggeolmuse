package repocheck

import (
	"fmt"
	"regexp"
	"strings"
	"testing"

	"sigs.k8s.io/yaml"
)

var (
	usesRef      = regexp.MustCompile(`(?m)^\s*-?\s*uses:\s*(\S+)`)
	baseImage    = regexp.MustCompile(`(?m)^FROM\s+(\S+)`)
	pinnedAction = regexp.MustCompile(`^[\w.-]+/[\w./-]+@[0-9a-f]{40}$`)
)

func TestExternalActionsArePinnedToCommit(t *testing.T) {
	var loose []string
	for _, path := range repoFiles(t, ".github", func(name string) bool { return strings.HasSuffix(name, ".yml") }) {
		for _, m := range usesRef.FindAllStringSubmatch(readRepoFile(t, path), -1) {
			ref := m[1]
			if strings.HasPrefix(ref, "./") || strings.HasPrefix(ref, "docker://") {
				continue
			}
			if !pinnedAction.MatchString(ref) {
				loose = append(loose, path+": "+ref)
			}
		}
	}
	if len(loose) > 0 {
		t.Errorf("커밋 SHA 로 고정 안 된 액션:\n%s", strings.Join(loose, "\n"))
	}
}

func TestBaseImagesArePinnedToDigest(t *testing.T) {
	var loose []string
	for _, path := range repoFiles(t, ".", func(name string) bool { return strings.Contains(name, "Dockerfile") }) {
		for _, m := range baseImage.FindAllStringSubmatch(readRepoFile(t, path), -1) {
			if !strings.Contains(m[1], "@sha256:") {
				loose = append(loose, path+": "+m[1])
			}
		}
	}
	if len(loose) > 0 {
		t.Errorf("digest 로 고정 안 된 베이스 이미지:\n%s", strings.Join(loose, "\n"))
	}
}

func TestChartImagesArePinnedToDigest(t *testing.T) {
	var loose []string
	for _, path := range repoFiles(t, "infra/k8s/charts/ggeolmuse", func(name string) bool {
		return strings.HasPrefix(name, "values") && strings.HasSuffix(name, ".yaml")
	}) {
		var values any
		if err := yaml.Unmarshal([]byte(readRepoFile(t, path)), &values); err != nil {
			t.Fatalf("%s: %v", path, err)
		}
		for _, image := range chartImages(values) {
			if !strings.Contains(image, "@sha256:") {
				loose = append(loose, path+": "+image)
			}
		}
	}
	if len(loose) > 0 {
		t.Errorf("digest 로 고정 안 된 차트 이미지(앱 이미지는 repository · tag 라 제외):\n%s", strings.Join(loose, "\n"))
	}
}

// chartImages 는 값 파일에서 image 키의 문자열 값과 images 묶음의 값(앱 이미지의 repository · tag 묶음은 문자열이 아니라 빠짐)
func chartImages(node any) []string {
	var found []string
	switch v := node.(type) {
	case map[string]any:
		for key, child := range v {
			switch {
			case key == "image":
				if s, ok := child.(string); ok {
					found = append(found, s)
					continue
				}
			case key == "images":
				if m, ok := child.(map[string]any); ok {
					for _, img := range m {
						found = append(found, fmt.Sprint(img))
					}
					continue
				}
			}
			found = append(found, chartImages(child)...)
		}
	case []any:
		for _, child := range v {
			found = append(found, chartImages(child)...)
		}
	}
	return found
}
