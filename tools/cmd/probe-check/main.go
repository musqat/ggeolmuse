// probe-check 는 렌더한 매니페스트의 Deployment · StatefulSet 컨테이너마다 readiness · liveness 검사가 있는지 대조한다
package main

import (
	"bufio"
	"errors"
	"fmt"
	"io"
	"os"

	appsv1 "k8s.io/api/apps/v1"
	corev1 "k8s.io/api/core/v1"
	utilyaml "k8s.io/apimachinery/pkg/util/yaml"
	"sigs.k8s.io/yaml"
)

// 워크로드 종류 · 이름과 검사할 컨테이너(네이티브 사이드카 포함)
type workload struct {
	kind, name string
	containers []corev1.Container
}

func main() {
	if len(os.Args) != 2 {
		fmt.Fprintln(os.Stderr, "사용: probe-check <렌더한 매니페스트>")
		os.Exit(2)
	}
	f, err := os.Open(os.Args[1])
	if err != nil {
		fmt.Println("FAIL  읽기 실패:", err)
		os.Exit(1)
	}
	defer f.Close()
	os.Exit(run(f, os.Stdout))
}

// run 은 컨테이너마다 결과 한 줄을 w 에 쓰고 종료 코드를 돌려줌(0 통과 · 1 실패)
func run(r io.Reader, w io.Writer) int {
	workloads, err := load(r)
	if err != nil {
		fmt.Fprintln(w, "FAIL  읽기 실패:", err)
		return 1
	}
	if len(workloads) == 0 {
		fmt.Fprintln(w, "FAIL  Deployment · StatefulSet 을 찾지 못함")
		return 1
	}
	code := 0
	for _, wl := range workloads {
		for _, c := range wl.containers {
			var missing []string
			if c.ReadinessProbe == nil {
				missing = append(missing, "readiness")
			}
			if c.LivenessProbe == nil {
				missing = append(missing, "liveness")
			}
			if len(missing) > 0 {
				fmt.Fprintf(w, "FAIL  %s/%s %s · %v 검사 없음\n", wl.kind, wl.name, c.Name, missing)
				code = 1
				continue
			}
			fmt.Fprintf(w, "ok    %s/%s %s\n", wl.kind, wl.name, c.Name)
		}
	}
	return code
}

// load 는 문서 단위로 읽어 Deployment · StatefulSet 만 고름
func load(r io.Reader) ([]workload, error) {
	var workloads []workload
	reader := utilyaml.NewYAMLReader(bufio.NewReader(r))
	for {
		doc, err := reader.Read()
		if errors.Is(err, io.EOF) {
			return workloads, nil
		}
		if err != nil {
			return nil, err
		}
		var head struct {
			Kind string `json:"kind"`
		}
		if err := yaml.Unmarshal(doc, &head); err != nil {
			return nil, err
		}
		switch head.Kind {
		case "Deployment":
			var d appsv1.Deployment
			if err := yaml.Unmarshal(doc, &d); err != nil {
				return nil, err
			}
			workloads = append(workloads, newWorkload(head.Kind, d.Name, d.Spec.Template))
		case "StatefulSet":
			var s appsv1.StatefulSet
			if err := yaml.Unmarshal(doc, &s); err != nil {
				return nil, err
			}
			workloads = append(workloads, newWorkload(head.Kind, s.Name, s.Spec.Template))
		}
	}
}

// newWorkload 는 컨테이너와 네이티브 사이드카(restartPolicy: Always 인 initContainer)
func newWorkload(kind, name string, tmpl corev1.PodTemplateSpec) workload {
	containers := append([]corev1.Container{}, tmpl.Spec.Containers...)
	for _, c := range tmpl.Spec.InitContainers {
		if c.RestartPolicy != nil && *c.RestartPolicy == corev1.ContainerRestartPolicyAlways {
			containers = append(containers, c)
		}
	}
	return workload{kind, name, containers}
}
