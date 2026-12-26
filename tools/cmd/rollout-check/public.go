package main

import (
	"cmp"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"slices"
	"strings"
	"time"
)

// offHoursText 는 운영 시간 밖 Cloudflare 안내 페이지(infra/cloudflare/offline-notice)의 제목
const offHoursText = "지금은 운영 시간이 아닙니다"

// smokePath 는 로그인 없이 게이트웨이 · market-data · DB 를 거치는 공개 경로
const smokePath = "/api/market/stocks?page=0&size=1"

// authPath 는 로그인 화면이 읽는 Keycloak realm 설정
const authPath = "/auth/realms/muscathan/.well-known/openid-configuration"

// frontMarker 는 빌드한 첫 화면(index.html)의 앱 자리
const frontMarker = `id="root"`

// probe 는 스모크 경로 하나와 본문 확인(문제 없으면 빈 문자열)
type probe struct {
	path  string
	check func(body []byte) string
}

// smokes 는 첫 화면 · 로그인 설정 · 공개 API 순서의 스모크 경로
var smokes = []probe{
	{"/", func(body []byte) string {
		if !strings.Contains(string(body), frontMarker) {
			return "첫 화면 표지 없음"
		}
		return ""
	}},
	{authPath, func(body []byte) string {
		var conf struct {
			Issuer string `json:"issuer"`
		}
		if json.Unmarshal(body, &conf) != nil || conf.Issuer == "" {
			return "realm 설정 없음"
		}
		return ""
	}},
	{smokePath, func(body []byte) string {
		var page struct {
			Content []json.RawMessage `json:"content"`
		}
		if json.Unmarshal(body, &page) != nil || len(page.Content) == 0 {
			return "종목 없음"
		}
		return ""
	}},
}

// public 은 ArgoCD API · 공개 주소 확인 설정
type public struct {
	argocd string
	app    string
	token  string
	// Cloudflare Access 서비스 토큰(비우면 안 실음)
	accessID     string
	accessSecret string
	site         string
	wait         time.Duration
	interval     time.Duration
	client       *http.Client
	// 지금 master 값 파일의 서비스별 태그(못 읽으면 nil, 비우면 안 봄)
	latest func(context.Context) map[string]string
	// ArgoCD 가 반영해야 할 커밋(비우면 안 봄, 태그만으로 반영을 가릴 수 없는 설정 내기 · 되돌리기용)
	revision string
	// got 커밋이 want 커밋을 품는지(뒤 릴리스 커밋이 덮은 경우, 비우면 같은 커밋만)
	contains func(got, want string) bool
	// 운영 시간 밖이면 건너뛰지 않고 실패
	requireOpen bool
}

// fatalError 는 다시 물어도 같은 ArgoCD 응답(Access 로그인으로 이동 · JSON 아님)
type fatalError struct{ msg string }

func (e fatalError) Error() string { return e.msg }

// appStatus 는 ArgoCD 애플리케이션의 동기화 · 상태와 배포된 이미지
type appStatus struct {
	Status struct {
		Sync struct {
			Status   string `json:"status"`
			Revision string `json:"revision"`
		} `json:"sync"`
		Health struct {
			Status string `json:"status"`
		} `json:"health"`
		Summary struct {
			Images []string `json:"images"`
		} `json:"summary"`
	} `json:"status"`
}

// runPublic 은 기대 태그 반영 · 정상 상태를 기다린 뒤 스모크 요청 한 번(종료 코드 0 통과 · 운영 시간 밖 건너뜀, 1 실패)
func runPublic(ctx context.Context, p public, want map[string]string, w io.Writer) int {
	if len(want) == 0 {
		fmt.Fprintln(w, "FAIL  대조할 태그 없음(-argocd 는 -values 와 같이)")
		return 1
	}
	deadline := time.Now().Add(p.wait)
	for {
		if p.offHours(ctx) {
			if p.requireOpen {
				fmt.Fprintf(w, "FAIL  %s 운영 시간 밖 · 롤아웃 · 스모크를 확인하지 못함\n", p.site)
				return 1
			}
			fmt.Fprintf(w, "SKIP  %s 운영 시간 밖 · 롤아웃 · 스모크 확인 건너뜀\n", p.site)
			fmt.Fprintln(w, "::warning::운영 시간 밖이라 롤아웃 · 스모크를 확인하지 않음 · 다음 날 아침 기동 뒤 확인")
			return 0
		}
		status, err := p.status(ctx)
		var stop fatalError
		if errors.As(err, &stop) {
			fmt.Fprintln(w, "FAIL  ArgoCD:", err)
			return 1
		}
		lines, ok := compare(status, err, want, nil)
		if !ok && err == nil && p.latest != nil && tagDiffers(status, want) {
			lines, ok = compare(status, err, want, p.latest(ctx))
		}
		if err == nil && p.revision != "" {
			line, same := revisionLine(status.Status.Sync.Revision, p.revision, p.contains)
			lines, ok = append(lines, line), ok && same
		}
		if ok {
			for _, line := range lines {
				fmt.Fprintln(w, "ok   ", line)
			}
			return p.smoke(ctx, w)
		}
		if !time.Now().Before(deadline) {
			for _, line := range lines {
				fmt.Fprintln(w, "FAIL ", line)
			}
			fmt.Fprintf(w, "FAIL  %s 안에 반영되지 않음\n", p.wait)
			return 1
		}
		select {
		case <-ctx.Done():
			fmt.Fprintln(w, "FAIL ", ctx.Err())
			return 1
		case <-time.After(p.interval):
		}
	}
}

// compare 는 서비스별 결과 줄과 전부 반영 · 정상 여부(뒤 릴리스가 바꾼 master 값 파일 태그가 배포됐으면 통과)
func compare(status appStatus, err error, want, latest map[string]string) ([]string, bool) {
	if err != nil {
		return []string{"ArgoCD: " + err.Error()}, false
	}
	sync, health := status.Status.Sync.Status, status.Status.Health.Status
	ok := sync == "Synced" && health == "Healthy"
	lines := []string{fmt.Sprintf("ArgoCD · %s · %s", sync, health)}
	services := make([]string, 0, len(want))
	for svc := range want {
		services = append(services, svc)
	}
	slices.Sort(services)
	for _, svc := range services {
		tags := deployedTags(status.Status.Summary.Images, svc)
		switch {
		case len(tags) == 0:
			lines, ok = append(lines, svc+" · 이미지 없음"), false
		case slices.Contains(tags, want[svc]):
			lines = append(lines, svc+" · "+want[svc])
		case latest[svc] != "" && latest[svc] != want[svc] && slices.Contains(tags, latest[svc]):
			lines = append(lines, fmt.Sprintf("%s · %s · 뒤 릴리스가 덮음(기대 %s)", svc, latest[svc], want[svc]))
		default:
			lines, ok = append(lines, fmt.Sprintf("%s · %s · 기대 %s", svc, strings.Join(tags, " · "), want[svc])), false
		}
	}
	return lines, ok
}

// revisionLine 은 ArgoCD 가 반영한 커밋 줄과 기대 커밋(또는 그것을 품은 뒤 커밋)인지(앞 일곱 자리로 보임)
func revisionLine(got, want string, contains func(got, want string) bool) (string, bool) {
	switch {
	case got == want:
		return "ArgoCD 리비전 · " + short(want), true
	case got != "" && contains != nil && contains(got, want):
		return fmt.Sprintf("ArgoCD 리비전 · %s · %s 을 품은 뒤 커밋", short(got), short(want)), true
	}
	return fmt.Sprintf("ArgoCD 리비전 · %s · 기대 %s", short(got), short(want)), false
}

func short(sha string) string {
	if len(sha) > 7 {
		return sha[:7]
	}
	return cmp.Or(sha, "없음")
}

// tagDiffers 는 이미지는 있는데 기대 태그가 없는 서비스가 있는지
func tagDiffers(status appStatus, want map[string]string) bool {
	for svc, tag := range want {
		if tags := deployedTags(status.Status.Summary.Images, svc); len(tags) > 0 && !slices.Contains(tags, tag) {
			return true
		}
	}
	return false
}

// deployedTags 는 ArgoCD 이미지 목록에서 서비스 이미지 저장소의 태그 전부(끝난 옛 파드의 이미지도 목록에 남음)
func deployedTags(images []string, svc string) []string {
	var tags []string
	for _, image := range images {
		repo, tag := splitImage(image)
		if repo == svc || strings.HasSuffix(repo, "/"+svc) {
			tags = append(tags, tag)
		}
	}
	return tags
}

// status 는 ArgoCD 애플리케이션 조회(읽기 전용 계정 토큰, 리다이렉트 안 따라감)
func (p public) status(ctx context.Context) (appStatus, error) {
	var status appStatus
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, p.argocd+"/api/v1/applications/"+p.app, nil)
	if err != nil {
		return status, err
	}
	req.Header.Set("Authorization", "Bearer "+p.token)
	if p.accessID != "" {
		req.Header.Set("CF-Access-Client-Id", p.accessID)
		req.Header.Set("CF-Access-Client-Secret", p.accessSecret)
	}
	client := *p.client
	client.CheckRedirect = func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }
	res, err := client.Do(req)
	if err != nil {
		return status, err
	}
	defer res.Body.Close()
	switch {
	case res.StatusCode >= 300 && res.StatusCode < 400:
		return status, fatalError{fmt.Sprintf("Access 로그인으로 넘어감(응답 %d)", res.StatusCode)}
	case res.StatusCode != http.StatusOK:
		return status, fmt.Errorf("응답 %d", res.StatusCode)
	}
	if err := json.NewDecoder(res.Body).Decode(&status); err != nil {
		return status, fatalError{"JSON 아닌 응답(" + res.Header.Get("Content-Type") + ")"}
	}
	return status, nil
}

// offHours 는 공개 주소가 운영 시간 밖 안내를 주는지(못 닿으면 운영 시간 안 장애로 봄)
func (p public) offHours(ctx context.Context) bool {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, p.site+"/", nil)
	if err != nil {
		return false
	}
	res, err := p.client.Do(req)
	if err != nil {
		return false
	}
	defer res.Body.Close()
	if res.StatusCode != http.StatusServiceUnavailable {
		return false
	}
	body, _ := io.ReadAll(io.LimitReader(res.Body, 64<<10))
	return strings.Contains(string(body), offHoursText)
}

// smoke 는 스모크 경로마다 200 과 기대한 본문을 주는지(하나라도 아니면 1)
func (p public) smoke(ctx context.Context, w io.Writer) int {
	code := 0
	for _, pr := range smokes {
		url := p.site + pr.path
		problem := p.fetch(ctx, url, pr.check)
		if problem != "" {
			fmt.Fprintf(w, "FAIL  스모크 %s · %s\n", url, problem)
			code = 1
			continue
		}
		fmt.Fprintf(w, "ok    스모크 %s · 200\n", url)
	}
	return code
}

// fetch 는 GET 한 번의 문제(연결 실패 · 200 아님 · 본문 확인 실패, 없으면 빈 문자열)
func (p public) fetch(ctx context.Context, url string, check func([]byte) string) string {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return err.Error()
	}
	res, err := p.client.Do(req)
	if err != nil {
		return err.Error()
	}
	defer res.Body.Close()
	if res.StatusCode != http.StatusOK {
		return fmt.Sprintf("응답 %d", res.StatusCode)
	}
	body, err := io.ReadAll(io.LimitReader(res.Body, 1<<20))
	if err != nil {
		return err.Error()
	}
	return check(body)
}
