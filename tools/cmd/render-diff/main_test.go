package main

import (
	"slices"
	"strings"
	"testing"
)

func TestResources(t *testing.T) {
	got, err := resources(strings.NewReader(`---
# Source: ggeolmuse/templates/a.yaml
apiVersion: v1
kind: ConfigMap
metadata:
  name: a
data:
  z: "1"
  y: "2"
---
# 주석만 있는 문서
---
apiVersion: v1
kind: Service
metadata:
  name: b
`))
	if err != nil {
		t.Fatal(err)
	}
	keys := make([]string, 0, len(got))
	for k := range got {
		keys = append(keys, k)
	}
	slices.Sort(keys)
	if !slices.Equal(keys, []string{"ConfigMap/a", "Service/b"}) {
		t.Fatalf("keys = %q", keys)
	}
	same, err := resources(strings.NewReader("kind: ConfigMap\ndata:\n  y: \"2\"\n  z: \"1\"\nmetadata:\n  name: a\napiVersion: v1\n"))
	if err != nil {
		t.Fatal(err)
	}
	if same["ConfigMap/a"] != got["ConfigMap/a"] {
		t.Errorf("키 순서만 다른 리소스가 다르게 나옴\n%s\n%s", same["ConfigMap/a"], got["ConfigMap/a"])
	}
}

func TestCompare(t *testing.T) {
	before := map[string]string{"Service/gone": "x", "ConfigMap/edit": "v: 1", "Deployment/same": "s"}
	after := map[string]string{"ConfigMap/edit": "v: 2", "Deployment/same": "s", "Secret/new": "n", "Job/new": "j"}
	d := compare(before, after)
	if !slices.Equal(d.added, []string{"Job/new", "Secret/new"}) {
		t.Errorf("added = %q, 기대 [Job/new Secret/new]", d.added)
	}
	if !slices.Equal(d.removed, []string{"Service/gone"}) {
		t.Errorf("removed = %q, 기대 [Service/gone]", d.removed)
	}
	if !slices.Equal(d.changed, []string{"ConfigMap/edit"}) {
		t.Errorf("changed = %q, 기대 [ConfigMap/edit]", d.changed)
	}
	if e := compare(after, after); len(e.added)+len(e.removed)+len(e.changed) != 0 {
		t.Errorf("같은 묶음인데 차이 %+v", e)
	}
}

func TestSummary(t *testing.T) {
	cases := []struct {
		d    diff
		want string
	}{
		{diff{}, "바뀜 없음"},
		{diff{removed: []string{"Service/tempo", "StatefulSet/tempo"}}, "삭제 2: Service/tempo · StatefulSet/tempo"},
		{diff{added: []string{"NetworkPolicy/egress-user"}, changed: []string{"ConfigMap/a"}}, "추가 1: NetworkPolicy/egress-user, 변경 1: ConfigMap/a"},
	}
	for _, c := range cases {
		if got := c.d.summary(); got != c.want {
			t.Errorf("summary = %q, 기대 %q", got, c.want)
		}
	}
}
