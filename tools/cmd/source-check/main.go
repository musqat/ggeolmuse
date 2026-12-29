// source-check 는 시세 · 주식 수 · 환율 공급원이 앱이 읽는 모양으로 답하는지 실제 요청 한 번씩으로 확인한다
package main

import (
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"os"
	"strconv"
	"strings"
	"time"
)

const (
	// 정상일 때 티커 약 1만, 직전 분기 주식 수 약 4천
	minTickers   = 5000
	minFrameRows = 2000
	// 주말과 이어진 휴장을 넘는 날 수
	maxCandleAge = 6 * 24 * time.Hour
	// 앱이 받는 환율 범위(Amounts 와 같음)
	minRate, maxRate = 500, 2000

	browserAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/127.0 Safari/537.36"
)

var (
	seoul  = time.FixedZone("KST", 9*60*60)
	client = &http.Client{Timeout: 30 * time.Second}
	// 아직 없는 자료(404)
	errNotFound = errors.New("응답 404")
)

type config struct {
	yahoo, secTickers, secFrames, exim string
	secAgent, eximKey                  string
	now                                time.Time
}

// source 는 공급원 하나(secret 이 비면 확인하지 못함)
type source struct {
	name, env, secret string
	check             func(config) (string, error)
}

func main() {
	skipMissing := flag.Bool("skip-missing", false, "시크릿 환경변수가 없는 공급원은 실패로 보지 않고 건너뜀")
	flag.Parse()
	cfg := config{
		yahoo:      "https://query1.finance.yahoo.com/v8/finance/chart",
		secTickers: "https://www.sec.gov/files/company_tickers.json",
		secFrames:  "https://data.sec.gov/api/xbrl/frames/dei/EntityCommonStockSharesOutstanding/shares",
		exim:       "https://oapi.koreaexim.go.kr/site/program/financial/exchangeJSON",
		secAgent:   os.Getenv("SEC_USER_AGENT"),
		eximKey:    os.Getenv("KOREAEXIM_API_KEY"),
		now:        time.Now(),
	}
	os.Exit(run(cfg, *skipMissing, os.Stdout))
}

func run(cfg config, skipMissing bool, out io.Writer) int {
	code := 0
	for _, s := range []source{
		{"yahoo", "", "-", checkYahoo},
		{"sec", "SEC_USER_AGENT", cfg.secAgent, checkSec},
		{"exim", "KOREAEXIM_API_KEY", cfg.eximKey, checkExim},
	} {
		if s.secret == "" {
			mark := "FAIL"
			if skipMissing {
				mark = "SKIP"
			} else {
				code = 1
			}
			fmt.Fprintf(out, "%s  %s · %s 없음\n", mark, s.name, s.env)
			continue
		}
		detail, err := s.check(cfg)
		if err != nil {
			fmt.Fprintf(out, "FAIL  %s · %v\n", s.name, err)
			code = 1
			continue
		}
		fmt.Fprintf(out, "ok    %s · %s\n", s.name, detail)
	}
	return code
}

// 일봉 · 수정 종가와 종가가 있는 마지막 날짜
func checkYahoo(cfg config) (string, error) {
	query := url.Values{
		"interval": {"1d"}, "events": {"div,splits"}, "includeAdjustedClose": {"true"},
		"period1": {strconv.FormatInt(cfg.now.AddDate(0, 0, -14).Unix(), 10)},
		"period2": {strconv.FormatInt(cfg.now.Unix(), 10)},
	}
	var body struct {
		Chart struct {
			Result []struct {
				Timestamp  []int64
				Indicators struct {
					Quote []struct{ Close []*float64 }
					Adj   []struct {
						Close []*float64 `json:"adjclose"`
					} `json:"adjclose"`
				}
			}
		}
	}
	if err := getJSON(cfg.yahoo+"/AAPL?"+query.Encode(), browserAgent, &body); err != nil {
		return "", err
	}
	if len(body.Chart.Result) == 0 || len(body.Chart.Result[0].Timestamp) == 0 {
		return "", errors.New("일봉 없음")
	}
	r := body.Chart.Result[0]
	if len(r.Indicators.Quote) == 0 || len(r.Indicators.Quote[0].Close) != len(r.Timestamp) {
		return "", errors.New("종가 칸이 일봉 수와 다름")
	}
	if len(r.Indicators.Adj) == 0 || len(r.Indicators.Adj[0].Close) != len(r.Timestamp) {
		return "", errors.New("수정 종가 칸이 일봉 수와 다름")
	}
	// 종가가 비어 온 마지막 일봉은 건너뜀
	last := len(r.Timestamp) - 1
	for last >= 0 && r.Indicators.Quote[0].Close[last] == nil {
		last--
	}
	if last < 0 {
		return "", errors.New("종가 있는 일봉 없음")
	}
	day := time.Unix(r.Timestamp[last], 0).UTC()
	if cfg.now.Sub(day) > maxCandleAge {
		return "", fmt.Errorf("마지막 종가 %s", day.Format(time.DateOnly))
	}
	return fmt.Sprintf("AAPL 일봉 %d개, 마지막 종가 %s", len(r.Timestamp), day.Format(time.DateOnly)), nil
}

// 티커 목록과 직전 분기(없으면 그 앞) 주식 수
func checkSec(cfg config) (string, error) {
	var tickers map[string]struct {
		CIK    int64 `json:"cik_str"`
		Ticker string
	}
	if err := getJSON(cfg.secTickers, cfg.secAgent, &tickers); err != nil {
		return "", fmt.Errorf("티커 목록 %w", err)
	}
	named := 0
	for _, t := range tickers {
		if t.CIK > 0 && t.Ticker != "" {
			named++
		}
	}
	if named < minTickers {
		return "", fmt.Errorf("티커 %d(%d 미만)", named, minTickers)
	}

	var thin error
	quarter := cfg.now.Year()*4 + (int(cfg.now.Month())-1)/3
	for back := 1; back <= 2; back++ {
		name := fmt.Sprintf("CY%dQ%dI", (quarter-back)/4, (quarter-back)%4+1)
		var frame struct {
			Data []struct {
				CIK int64
				End string
				Val float64
			}
		}
		err := getJSON(cfg.secFrames+"/"+name+".json", cfg.secAgent, &frame)
		if errors.Is(err, errNotFound) {
			continue
		}
		if err != nil {
			return "", fmt.Errorf("%s %w", name, err)
		}
		rows := 0
		for _, d := range frame.Data {
			if _, err := time.Parse(time.DateOnly, d.End); err == nil && d.CIK > 0 && d.Val > 0 {
				rows++
			}
		}
		if rows < minFrameRows {
			thin = errors.Join(thin, fmt.Errorf("%s 주식 수 %d(%d 미만)", name, rows, minFrameRows))
			continue
		}
		return fmt.Sprintf("티커 %d, %s 주식 수 %d", named, name, rows), nil
	}
	if thin != nil {
		return "", thin
	}
	return "", errors.New("앞 두 분기 주식 수 없음")
}

// 가장 최근 고시일의 USD 기준율(휴일 · 고시 전은 빈 목록)
func checkExim(cfg config) (string, error) {
	today := cfg.now.In(seoul)
	for back := 1; back <= 10; back++ {
		day := today.AddDate(0, 0, -back)
		query := url.Values{"authkey": {cfg.eximKey}, "searchdate": {day.Format("20060102")}, "data": {"AP01"}}
		var items []struct {
			Result int
			Unit   string `json:"cur_unit"`
			Rate   string `json:"deal_bas_r"`
		}
		if err := getJSON(cfg.exim+"?"+query.Encode(), browserAgent, &items); err != nil {
			return "", err
		}
		for _, item := range items {
			// 1 정상, 2 자료 코드 · 3 인증 키 · 4 하루 횟수 오류(모두 응답 200)
			if item.Result != 1 {
				return "", fmt.Errorf("결과 코드 %d", item.Result)
			}
			if !strings.HasPrefix(item.Unit, "USD") {
				continue
			}
			rate, err := strconv.ParseFloat(strings.ReplaceAll(item.Rate, ",", ""), 64)
			got := fmt.Sprintf("%s USD %v", day.Format(time.DateOnly), rate)
			if err != nil || rate < minRate || rate > maxRate {
				return "", errors.New(got)
			}
			return got, nil
		}
	}
	return "", errors.New("열흘 동안 고시된 USD 환율 없음")
}

// 응답 200 의 JSON 을 읽음(오류에 주소를 넣지 않음, 수출입은행 주소에 인증 키가 있음)
func getJSON(address, agent string, into any) error {
	req, err := http.NewRequest(http.MethodGet, address, nil)
	if err != nil {
		return errors.New("주소 오류")
	}
	req.Header.Set("User-Agent", agent)
	req.Header.Set("Accept", "application/json, text/plain, */*")
	req.Header.Set("Accept-Language", "en-US,en;q=0.9")
	res, err := client.Do(req)
	if err != nil {
		var wrapped *url.Error
		if errors.As(err, &wrapped) {
			err = wrapped.Err
		}
		return fmt.Errorf("연결 실패: %w", err)
	}
	defer res.Body.Close()
	if res.StatusCode == http.StatusNotFound {
		return errNotFound
	}
	if res.StatusCode != http.StatusOK {
		return fmt.Errorf("응답 %d", res.StatusCode)
	}
	if err := json.NewDecoder(res.Body).Decode(into); err != nil {
		return errors.New("JSON 아님 또는 모양이 다름")
	}
	return nil
}
