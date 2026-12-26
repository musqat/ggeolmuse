package main

import (
	"bytes"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"k8s.io/client-go/kubernetes"
	"k8s.io/client-go/rest"
)

var now = time.Date(2026, 12, 22, 9, 0, 0, 0, time.UTC)

// API 서버의 서비스 프록시 자리에서 Loki 처럼 답함(받은 쿼리를 돌려줌)
func fakeLoki(t *testing.T, status int, body string) (kubernetes.Interface, *http.Request) {
	t.Helper()
	seen := &http.Request{}
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		*seen = *r.Clone(r.Context())
		w.WriteHeader(status)
		fmt.Fprint(w, body)
	}))
	t.Cleanup(server.Close)
	client, err := kubernetes.NewForConfig(&rest.Config{Host: server.URL})
	if err != nil {
		t.Fatal(err)
	}
	return client, seen
}

func TestSelector(t *testing.T) {
	cases := []struct {
		name string
		opts options
		want string
	}{
		{"앱만", options{app: "trade-service"}, `{app="trade-service"}`},
		{"수준", options{app: "trade-service", level: "error"}, "{app=\"trade-service\"} |~ \"\\\"level\\\": ?\\\"ERROR\\\"\""},
		{"정규식", options{app: "user-service", grep: `DLT|"401"`}, "{app=\"user-service\"} |~ \"DLT|\\\"401\\\"\""},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			if got := selector(c.opts); got != c.want {
				t.Errorf("%s, 기대 %s", got, c.want)
			}
		})
	}
}

func TestLinesPrintsTimeLevelMessageOldestFirst(t *testing.T) {
	client, seen := fakeLoki(t, 200, `{"data":{"result":[
	 {"stream":{"pod":"trade-service-1"},"values":[
	  ["1797929756901000000","{\"log\":{\"level\":\"ERROR\"},\"message\":\"Not authorized\"}"],
	  ["1797929756000000000","plain line"]]},
	 {"stream":{"pod":"trade-service-2"},"values":[["1797929756500000000","{\"log\":{\"level\":\"INFO\"},\"message\":\"started\"}"]]}]}}`)
	var out bytes.Buffer
	if err := run(t.Context(), client, options{app: "trade-service", since: time.Hour, limit: 5}, now, &out); err != nil {
		t.Fatal(err)
	}
	want := "12-22 17:55:56 trade-service-1 plain line\n" +
		"12-22 17:55:56 trade-service-2 INFO started\n" +
		"12-22 17:55:56 trade-service-1 ERROR Not authorized\n"
	if out.String() != want {
		t.Errorf("출력\n%s기대\n%s", out.String(), want)
	}
	if got := seen.URL.Path; got != "/api/v1/namespaces/monitoring/services/http:loki-logs:3100/proxy/loki/api/v1/query_range" {
		t.Errorf("경로 %s", got)
	}
	if q := seen.URL.Query(); q.Get("limit") != "5" || q.Get("start") != "1797926400000000000" || q.Get("end") != "1797930000000000000" {
		t.Errorf("범위 %v", q)
	}
}

func TestCount(t *testing.T) {
	client, seen := fakeLoki(t, 200, `{"data":{"result":[{"metric":{},"value":[1797930000,"42"]}]}}`)
	var out bytes.Buffer
	if err := run(t.Context(), client, options{app: "chat-service", since: 90 * time.Minute, count: true}, now, &out); err != nil {
		t.Fatal(err)
	}
	if out.String() != "42\n" {
		t.Errorf("출력 %q", out.String())
	}
	if got := seen.URL.Query().Get("query"); got != `sum(count_over_time({app="chat-service"}[5400s]))` {
		t.Errorf("쿼리 %s", got)
	}
}

// 한 줄도 없으면 0(빈 결과를 오류로 보지 않음)
func TestCountOfNothingIsZero(t *testing.T) {
	client, _ := fakeLoki(t, 200, `{"data":{"result":[]}}`)
	var out bytes.Buffer
	if err := run(t.Context(), client, options{app: "x", since: time.Hour, count: true}, now, &out); err != nil || out.String() != "0\n" {
		t.Errorf("%v %q", err, out.String())
	}
}

func TestLokiErrorIsReported(t *testing.T) {
	client, _ := fakeLoki(t, 400, "parse error at line 1")
	err := run(t.Context(), client, options{app: "x", since: time.Hour}, now, &bytes.Buffer{})
	if err == nil || !strings.Contains(err.Error(), "parse error") {
		t.Errorf("오류 %v", err)
	}
}
