package main

import (
	"bytes"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

// 2026-12-22(화) 07:10 KST
var now = time.Date(2026, 12, 21, 22, 10, 0, 0, time.UTC)

const (
	yahooOK = `{"chart":{"result":[{"timestamp":[1797604200,1797863400],"indicators":{"quote":[{"close":[337.7,342.0]}],"adjclose":[{"adjclose":[337.7,342.0]}]}}]}}`
	eximOK  = `[{"result":1,"cur_unit":"EUR","deal_bas_r":"1,600.1"},{"result":1,"cur_unit":"USD","deal_bas_r":"1,382.5"}]`
)

// 티커 n 개 목록
func tickers(n int) string {
	var rows []string
	for i := range n {
		rows = append(rows, fmt.Sprintf(`"%d":{"cik_str":%d,"ticker":"T%d","title":"x"}`, i, i+1, i))
	}
	return "{" + strings.Join(rows, ",") + "}"
}

// 회사 n 곳의 주식 수
func frame(n int) string {
	var rows []string
	for i := range n {
		rows = append(rows, fmt.Sprintf(`{"cik":%d,"end":"2026-10-30","val":1000}`, i+1))
	}
	// 소수로 적은 회사도 있음
	rows[0] = strings.Replace(rows[0], "1000", "1000.5", 1)
	return `{"data":[` + strings.Join(rows, ",") + `]}`
}

type reply struct {
	status int
	body   string
}

// 경로마다 정한 응답을 주는 가짜 공급원
func fakeSources(t *testing.T, replies map[string]reply) config {
	t.Helper()
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if strings.HasPrefix(r.URL.Path, "/sec") && r.Header.Get("User-Agent") != "ggeolmuse test@example.org" {
			w.WriteHeader(http.StatusForbidden)
			return
		}
		got, ok := replies[r.URL.Path]
		if !ok {
			got = reply{http.StatusNotFound, ""}
		}
		w.WriteHeader(got.status)
		fmt.Fprint(w, got.body)
	}))
	t.Cleanup(server.Close)
	return config{
		yahoo: server.URL + "/yahoo", secTickers: server.URL + "/sec/tickers", secFrames: server.URL + "/sec/frames",
		exim: server.URL + "/exim", secAgent: "ggeolmuse test@example.org", eximKey: "s3cret-key", now: now,
	}
}

func healthy() map[string]reply {
	return map[string]reply{
		"/yahoo/AAPL":                {200, yahooOK},
		"/sec/tickers":               {200, tickers(minTickers)},
		"/sec/frames/CY2026Q3I.json": {200, frame(minFrameRows)},
		"/exim":                      {200, eximOK},
	}
}

func TestRun(t *testing.T) {
	blocked := "<html><title>Access Denied</title></html>"
	cases := []struct {
		name  string
		path  string
		reply reply
		code  int
		want  string
	}{
		{"세 곳 모두 앱이 읽는 모양이면 통과", "", reply{}, 0, "ok    exim · 2026-12-21 USD 1382.5"},
		{"Yahoo 가 막으면 실패", "/yahoo/AAPL", reply{403, blocked}, 1, "FAIL  yahoo · 응답 403"},
		{"200 에 차단 화면을 주면 실패", "/yahoo/AAPL", reply{200, blocked}, 1, "FAIL  yahoo · JSON 아님"},
		{"일봉이 비면 실패", "/yahoo/AAPL", reply{200, `{"chart":{"result":[{"timestamp":[],"indicators":{"quote":[{}]}}]}}`}, 1, "FAIL  yahoo · 일봉 없음"},
		{"마지막 일봉의 종가만 비면 그 앞 일봉으로 통과", "/yahoo/AAPL",
			reply{200, strings.ReplaceAll(yahooOK, "342.0", "null")}, 0, "ok    yahoo · AAPL 일봉 2개, 마지막 종가 2026-12-18"},
		{"종가가 모두 비면 실패", "/yahoo/AAPL",
			reply{200, strings.NewReplacer("337.7", "null", "342.0", "null").Replace(yahooOK)}, 1, "FAIL  yahoo · 종가 있는 일봉 없음"},
		{"종가 칸이 일봉 수와 다르면 실패", "/yahoo/AAPL",
			reply{200, strings.Replace(yahooOK, `"close":[337.7,342.0]`, `"close":[337.7]`, 1)}, 1, "FAIL  yahoo · 종가 칸이 일봉 수와 다름"},
		{"마지막 일봉은 새것이어도 종가가 오래되면 실패", "/yahoo/AAPL",
			reply{200, strings.NewReplacer("1797604200", "1796000000", "342.0", "null").Replace(yahooOK)}, 1, "FAIL  yahoo · 마지막 종가 2026-11-30"},
		{"마지막 일봉이 오래되면 실패", "/yahoo/AAPL",
			reply{200, `{"chart":{"result":[{"timestamp":[1796000000],"indicators":{"quote":[{"close":[1.0]}],"adjclose":[{"adjclose":[1.0]}]}}]}}`}, 1, "FAIL  yahoo · 마지막 종가 2026-11-30"},
		{"수정 종가 칸이 없으면 실패", "/yahoo/AAPL",
			reply{200, `{"chart":{"result":[{"timestamp":[1797863400],"indicators":{"quote":[{"close":[342.0]}]}}]}}`}, 1, "FAIL  yahoo · 수정 종가"},
		{"티커 목록이 줄면 실패", "/sec/tickers", reply{200, tickers(10)}, 1, "FAIL  sec · 티커 10"},
		{"주식 수 칸 이름이 바뀌면 실패", "/sec/frames/CY2026Q3I.json",
			reply{200, strings.ReplaceAll(frame(minFrameRows), `"val"`, `"value"`)}, 1, "FAIL  sec · CY2026Q3I 주식 수 0"},
		{"인증 키가 틀리면(200 에 결과 코드 3) 실패", "/exim", reply{200, `[{"result":3,"cur_unit":null,"deal_bas_r":null}]`}, 1, "FAIL  exim · 결과 코드 3"},
		{"환율이 범위 밖이면 실패", "/exim", reply{200, `[{"result":1,"cur_unit":"USD","deal_bas_r":"13.8"}]`}, 1, "FAIL  exim · 2026-12-21 USD 13.8"},
		{"열흘 내내 빈 응답이면 실패", "/exim", reply{200, `[]`}, 1, "FAIL  exim · 열흘"},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			replies := healthy()
			if c.path != "" {
				replies[c.path] = c.reply
			}
			var out bytes.Buffer
			if code := run(fakeSources(t, replies), false, &out); code != c.code {
				t.Errorf("종료 코드 %d, 기대 %d", code, c.code)
			}
			if !strings.Contains(out.String(), c.want) {
				t.Errorf("출력에 %q 없음\n%s", c.want, out.String())
			}
		})
	}
}

// 이번 분기 직전 프레임이 아직 없으면 그 앞 분기로
func TestSecFallsBackOneQuarter(t *testing.T) {
	replies := healthy()
	delete(replies, "/sec/frames/CY2026Q3I.json")
	replies["/sec/frames/CY2026Q2I.json"] = reply{200, frame(minFrameRows)}
	var out bytes.Buffer
	if code := run(fakeSources(t, replies), false, &out); code != 0 || !strings.Contains(out.String(), "CY2026Q2I") {
		t.Errorf("종료 코드 %d\n%s", code, out.String())
	}
}

// 분기가 막 끝나 직전 프레임이 덜 찼으면 그 앞 분기로
func TestSecFallsBackFromThinFrame(t *testing.T) {
	replies := healthy()
	replies["/sec/frames/CY2026Q3I.json"] = reply{200, frame(minFrameRows - 1)}
	replies["/sec/frames/CY2026Q2I.json"] = reply{200, frame(minFrameRows)}
	var out bytes.Buffer
	if code := run(fakeSources(t, replies), false, &out); code != 0 || !strings.Contains(out.String(), "CY2026Q2I") {
		t.Errorf("종료 코드 %d\n%s", code, out.String())
	}
}

func TestMissingSecrets(t *testing.T) {
	for _, c := range []struct {
		skip bool
		code int
		want string
	}{{false, 1, "FAIL  exim · KOREAEXIM_API_KEY 없음"}, {true, 0, "SKIP  exim · KOREAEXIM_API_KEY 없음"}} {
		cfg := fakeSources(t, healthy())
		cfg.eximKey = ""
		var out bytes.Buffer
		if code := run(cfg, c.skip, &out); code != c.code || !strings.Contains(out.String(), c.want) {
			t.Errorf("skip=%v 종료 코드 %d\n%s", c.skip, code, out.String())
		}
	}
}

// 연결 실패 메시지에 인증 키가 든 주소가 안 남음
func TestErrorsHideTheKey(t *testing.T) {
	cfg := fakeSources(t, healthy())
	cfg.exim = "http://127.0.0.1:1/exim"
	var out bytes.Buffer
	if code := run(cfg, false, &out); code != 1 {
		t.Errorf("종료 코드 %d", code)
	}
	if strings.Contains(out.String(), cfg.eximKey) || strings.Contains(out.String(), "authkey") {
		t.Errorf("출력에 인증 키 주소\n%s", out.String())
	}
}
