// loki-query 는 운영 Loki 의 앱 로그를 쿠버네티스 API 서버를 거쳐 읽어 줄이나 줄 수를 출력한다(포트를 따로 열지 않음)
package main

import (
	"cmp"
	"context"
	"encoding/json"
	"flag"
	"fmt"
	"io"
	"os"
	"slices"
	"strconv"
	"strings"
	"time"

	"github.com/musqat/ggeolmuse/tools/internal/kube"
	"k8s.io/client-go/kubernetes"
)

var seoul = time.FixedZone("KST", 9*60*60)

type options struct {
	app, level, grep string
	since            time.Duration
	limit            int
	count            bool
}

func main() {
	var o options
	flag.StringVar(&o.app, "app", "", "앱 이름(예: trade-service)")
	flag.StringVar(&o.level, "level", "", "로그 수준(예: error)")
	flag.StringVar(&o.grep, "grep", "", "줄에서 찾을 정규식")
	flag.DurationVar(&o.since, "since", time.Hour, "지금부터 거슬러 볼 시간(최대 168h)")
	flag.IntVar(&o.limit, "limit", 50, "가장 최근 몇 줄")
	flag.BoolVar(&o.count, "count", false, "줄 대신 줄 수만")
	kubeconfig := flag.String("kubeconfig", "", "kubeconfig 경로(비우면 KUBECONFIG · ~/.kube/config)")
	flag.Parse()
	if o.app == "" || flag.NArg() > 0 {
		fmt.Fprintln(os.Stderr, "사용: loki-query -app <앱> [-level error] [-grep <정규식>] [-since 1h] [-limit 50 | -count]")
		os.Exit(2)
	}
	client, err := kube.Client(*kubeconfig)
	if err != nil {
		fmt.Println("FAIL  kubeconfig:", err)
		os.Exit(1)
	}
	ctx, cancel := context.WithTimeout(context.Background(), time.Minute)
	defer cancel()
	if err := run(ctx, client, o, time.Now(), os.Stdout); err != nil {
		fmt.Println("FAIL ", err)
		os.Exit(1)
	}
}

func run(ctx context.Context, client kubernetes.Interface, o options, now time.Time, out io.Writer) error {
	if o.count {
		return count(ctx, client, o, now, out)
	}
	return lines(ctx, client, o, now, out)
}

// 앱 · 수준 · 정규식으로 거르는 LogQL(chat 로그는 콜론 뒤에 빈칸이 있는 JSON)
func selector(o options) string {
	query := "{app=" + strconv.Quote(o.app) + "}"
	if o.level != "" {
		query += " |~ " + strconv.Quote(`"level": ?"`+strings.ToUpper(o.level)+`"`)
	}
	if o.grep != "" {
		query += " |~ " + strconv.Quote(o.grep)
	}
	return query
}

func count(ctx context.Context, client kubernetes.Interface, o options, now time.Time, out io.Writer) error {
	var body struct {
		Data struct {
			Result []struct{ Value [2]any }
		}
	}
	query := fmt.Sprintf("sum(count_over_time(%s[%ds]))", selector(o), int(o.since.Seconds()))
	if err := get(ctx, client, "query", map[string]string{"query": query, "time": nanos(now)}, &body); err != nil {
		return err
	}
	total := any("0")
	if len(body.Data.Result) > 0 {
		total = body.Data.Result[0].Value[1]
	}
	fmt.Fprintln(out, total)
	return nil
}

// 오래된 줄부터 시각 · 파드 · 수준 · 메시지
func lines(ctx context.Context, client kubernetes.Interface, o options, now time.Time, out io.Writer) error {
	var body struct {
		Data struct {
			Result []struct {
				Stream struct{ Pod string }
				Values [][2]string
			}
		}
	}
	params := map[string]string{
		"query": selector(o), "limit": strconv.Itoa(o.limit), "start": nanos(now.Add(-o.since)), "end": nanos(now),
	}
	if err := get(ctx, client, "query_range", params, &body); err != nil {
		return err
	}
	type entry struct {
		at   int64
		text string
	}
	var found []entry
	for _, stream := range body.Data.Result {
		for _, value := range stream.Values {
			at, err := strconv.ParseInt(value[0], 10, 64)
			if err != nil {
				return fmt.Errorf("시각 %q", value[0])
			}
			when := time.Unix(0, at).In(seoul).Format("01-02 15:04:05")
			found = append(found, entry{at, when + " " + stream.Stream.Pod + " " + short(value[1])})
		}
	}
	slices.SortStableFunc(found, func(a, b entry) int { return cmp.Compare(a.at, b.at) })
	for _, e := range found {
		fmt.Fprintln(out, e.text)
	}
	return nil
}

// JSON 로그는 수준과 메시지만, 아니면 줄 그대로
func short(line string) string {
	var record struct {
		Log     struct{ Level string }
		Message string
	}
	if json.Unmarshal([]byte(line), &record) != nil || record.Message == "" {
		return line
	}
	return strings.TrimSpace(record.Log.Level + " " + record.Message)
}

func nanos(t time.Time) string {
	return strconv.FormatInt(t.UnixNano(), 10)
}

// API 서버의 서비스 프록시로 Loki 를 부름
func get(ctx context.Context, client kubernetes.Interface, api string, params map[string]string, into any) error {
	raw, err := client.CoreV1().Services("monitoring").ProxyGet("http", "loki-logs", "3100", "/loki/api/v1/"+api, params).DoRaw(ctx)
	if err != nil {
		return fmt.Errorf("Loki 조회 실패: %w %s", err, strings.TrimSpace(string(raw)))
	}
	if err := json.Unmarshal(raw, into); err != nil {
		return fmt.Errorf("Loki 응답을 못 읽음: %w", err)
	}
	return nil
}
