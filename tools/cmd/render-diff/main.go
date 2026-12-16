// render-diff 는 기준 브랜치에서 갈라진 곳과 지금 작업 트리의 차트를 운영 · kind · 기본 값으로 렌더해 리소스마다 추가 · 삭제 · 변경을 보인다
package main

import (
	"archive/tar"
	"errors"
	"flag"
	"fmt"
	"io"
	"os"
	"os/exec"
	"path/filepath"
	"sort"
	"strings"

	utilyaml "k8s.io/apimachinery/pkg/util/yaml"
	"sigs.k8s.io/yaml"
)

// 리포 안 차트 폴더
const chartDir = "infra/k8s/charts/ggeolmuse"

// 비교할 값 묶음(차트 폴더 안 -f 파일, 없으면 values.yaml 만)
var valueSets = []struct {
	name  string
	files []string
}{
	{"운영", []string{"values-prod.yaml"}},
	{"kind", []string{"values-prod.yaml", "values-kind.yaml"}},
	{"기본", nil},
}

// 리소스 키 묶음별 바뀐 것
type diff struct {
	added, removed, changed []string
}

func main() {
	base := flag.String("base", "origin/master", "비교 기준(이 커밋과 HEAD 가 갈라진 곳의 차트와 견줌)")
	verbose := flag.Bool("v", false, "바뀐 리소스의 줄 단위 diff 도")
	flag.Parse()
	if err := run(*base, *verbose, os.Stdout); err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(2)
	}
}

func run(base string, verbose bool, w io.Writer) error {
	top, err := git("", "rev-parse", "--show-toplevel")
	if err != nil {
		return err
	}
	fork, err := git(top, "merge-base", base, "HEAD")
	if err != nil {
		return err
	}
	tmp, err := os.MkdirTemp("", "render-diff-")
	if err != nil {
		return err
	}
	defer os.RemoveAll(tmp)
	if err := extract(top, fork, filepath.Join(tmp, "base")); err != nil {
		return err
	}
	fmt.Fprintf(w, "기준 %s(%s 에서 갈라진 곳)\n", fork[:8], base)
	for _, vs := range valueSets {
		before, err := render(filepath.Join(tmp, "base", chartDir), vs.files)
		if err != nil {
			return fmt.Errorf("기준 %s 렌더: %w", vs.name, err)
		}
		after, err := render(filepath.Join(top, chartDir), vs.files)
		if err != nil {
			return fmt.Errorf("지금 %s 렌더: %w", vs.name, err)
		}
		d := compare(before, after)
		fmt.Fprintf(w, "%s: %s\n", vs.name, d.summary())
		if verbose {
			for _, k := range d.changed {
				if err := lineDiff(w, tmp, k, before[k], after[k]); err != nil {
					return err
				}
			}
		}
	}
	return nil
}

// compare 는 키별 정규화한 리소스 두 묶음에서 추가 · 삭제 · 변경 키를 이름 순으로
func compare(before, after map[string]string) diff {
	var d diff
	for k, b := range before {
		a, ok := after[k]
		if !ok {
			d.removed = append(d.removed, k)
		} else if a != b {
			d.changed = append(d.changed, k)
		}
	}
	for k := range after {
		if _, ok := before[k]; !ok {
			d.added = append(d.added, k)
		}
	}
	sort.Strings(d.added)
	sort.Strings(d.removed)
	sort.Strings(d.changed)
	return d
}

// summary 는 한 줄 요약(바뀐 게 없으면 "바뀜 없음")
func (d diff) summary() string {
	var parts []string
	for _, p := range []struct {
		label string
		keys  []string
	}{{"추가", d.added}, {"삭제", d.removed}, {"변경", d.changed}} {
		if len(p.keys) > 0 {
			parts = append(parts, fmt.Sprintf("%s %d: %s", p.label, len(p.keys), strings.Join(p.keys, " · ")))
		}
	}
	if len(parts) == 0 {
		return "바뀜 없음"
	}
	return strings.Join(parts, ", ")
}

// resources 는 여러 문서 YAML 을 종류/이름 키와 키 순서를 맞춘 YAML 로(빈 문서 · 주석만 있는 문서는 뺌)
func resources(r io.Reader) (map[string]string, error) {
	out := map[string]string{}
	dec := utilyaml.NewYAMLOrJSONDecoder(r, 4096)
	for {
		var obj map[string]any
		if err := dec.Decode(&obj); err != nil {
			if errors.Is(err, io.EOF) {
				return out, nil
			}
			return nil, err
		}
		if len(obj) == 0 {
			continue
		}
		kind, _ := obj["kind"].(string)
		meta, _ := obj["metadata"].(map[string]any)
		name, _ := meta["name"].(string)
		norm, err := yaml.Marshal(obj)
		if err != nil {
			return nil, err
		}
		out[kind+"/"+name] = string(norm)
	}
}

// render 는 차트를 helm template 으로 렌더해 리소스 묶음으로
func render(chart string, files []string) (map[string]string, error) {
	args := []string{"template", "ggeolmuse", chart}
	for _, f := range files {
		args = append(args, "-f", filepath.Join(chart, f))
	}
	cmd := exec.Command("helm", args...)
	var stderr strings.Builder
	cmd.Stderr = &stderr
	out, err := cmd.Output()
	if err != nil {
		return nil, fmt.Errorf("%w: %s", err, strings.TrimSpace(stderr.String()))
	}
	return resources(strings.NewReader(string(out)))
}

// extract 는 커밋의 차트 폴더를 git archive 로 dir 아래에 꺼냄(작업 트리는 그대로)
func extract(top, commit, dir string) error {
	cmd := exec.Command("git", "-C", top, "archive", "--format=tar", commit, chartDir)
	pipe, err := cmd.StdoutPipe()
	if err != nil {
		return err
	}
	if err := cmd.Start(); err != nil {
		return err
	}
	tr := tar.NewReader(pipe)
	for {
		h, err := tr.Next()
		if errors.Is(err, io.EOF) {
			break
		}
		if err != nil {
			return err
		}
		path := filepath.Join(dir, filepath.FromSlash(h.Name))
		if !strings.HasPrefix(path, filepath.Clean(dir)+string(os.PathSeparator)) {
			return fmt.Errorf("차트 밖 경로: %s", h.Name)
		}
		switch h.Typeflag {
		case tar.TypeDir:
			if err := os.MkdirAll(path, 0o755); err != nil {
				return err
			}
		case tar.TypeReg:
			if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
				return err
			}
			f, err := os.Create(path)
			if err != nil {
				return err
			}
			if _, err := io.Copy(f, tr); err != nil {
				f.Close()
				return err
			}
			if err := f.Close(); err != nil {
				return err
			}
		}
	}
	// tar 끝 표시 뒤 채움 블록까지 읽어야 git 이 쓰기를 끝냄
	if _, err := io.Copy(io.Discard, pipe); err != nil {
		return err
	}
	return cmd.Wait()
}

// lineDiff 는 바뀐 리소스 하나의 줄 단위 diff(git diff --no-index)
func lineDiff(w io.Writer, tmp, key, before, after string) error {
	a, b := filepath.Join(tmp, "before.yaml"), filepath.Join(tmp, "after.yaml")
	if err := os.WriteFile(a, []byte(before), 0o644); err != nil {
		return err
	}
	if err := os.WriteFile(b, []byte(after), 0o644); err != nil {
		return err
	}
	out, _ := exec.Command("git", "diff", "--no-index", "--no-color", "-U2", a, b).Output()
	lines := strings.Split(string(out), "\n")
	fmt.Fprintf(w, "  %s\n", key)
	for _, l := range lines {
		if strings.HasPrefix(l, "@@") || strings.HasPrefix(l, "+") && !strings.HasPrefix(l, "+++") ||
			strings.HasPrefix(l, "-") && !strings.HasPrefix(l, "---") || strings.HasPrefix(l, " ") {
			fmt.Fprintf(w, "    %s\n", l)
		}
	}
	return nil
}

// git 은 dir 에서 git 을 돌려 앞뒤 공백을 뺀 출력을
func git(dir string, args ...string) (string, error) {
	if dir != "" {
		args = append([]string{"-C", dir}, args...)
	}
	out, err := exec.Command("git", args...).Output()
	if err != nil {
		return "", fmt.Errorf("git %s: %w", strings.Join(args, " "), err)
	}
	return strings.TrimSpace(string(out)), nil
}
