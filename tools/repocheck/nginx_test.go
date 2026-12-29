package repocheck

import (
	"regexp"
	"strings"
	"testing"
)

// log_format 하나(이름 · 형식)
var nginxLogFormat = regexp.MustCompile(`(?s)log_format\s+(\S+)\s+(.*?);`)

// 메일 링크의 토큰이 든 쿼리 · Referer 를 접근 로그에 남기지 않음(client_error 는 화면이 보낸 오류 값이라 뺌)
func TestFrontendAccessLogLeavesOutQueries(t *testing.T) {
	conf := readRepoFile(t, "frontend-web/nginx.conf")
	formats := map[string]string{}
	for _, m := range nginxLogFormat.FindAllStringSubmatch(conf, -1) {
		formats[m[1]] = m[2]
	}
	logs := regexp.MustCompile(`access_log\s+(\S+)(?:\s+(\S+))?;`).FindAllStringSubmatch(conf, -1)
	server := false
	for _, m := range logs {
		if m[2] == "client_error" {
			continue
		}
		server = true
		format, ok := formats[m[2]]
		if !ok {
			t.Errorf("access_log %s: 정의한 형식이 없어 기본 형식(쿼리 · Referer 포함)으로 남음", m[1])
		}
		for _, leak := range []string{"$request ", `$request"`, "$request_uri", "$args", "$query_string", "$http_referer"} {
			if strings.Contains(format, leak) {
				t.Errorf("log_format %s 에 %s 있음(메일 링크의 토큰이 로그에 남음)", m[2], strings.Trim(leak, ` "`))
			}
		}
	}
	if !strings.Contains(conf, "log_not_found off;") {
		t.Error("없는 파일의 오류 로그에 Referer(메일 링크의 토큰)가 남음")
	}
	if !server {
		t.Error("서버 전체의 access_log 가 없어 기본 형식(쿼리 · Referer 포함)으로 남음")
	}
}

// 새 빌드 파일이 아직 없는 파드의 404 를 CDN 이 저장하지 않음
func TestFrontendMissingAssetsAreNotCached(t *testing.T) {
	conf := readRepoFile(t, "frontend-web/nginx.conf")
	_, assets, _ := strings.Cut(conf, "location ^~ /assets/ {")
	assets, _, _ = strings.Cut(assets, "}")
	if !strings.Contains(assets, "add_header Cache-Control $error_cache always;") {
		t.Error("/assets/ 의 오류 응답에 Cache-Control 이 붙지 않음")
	}
	if !regexp.MustCompile(`(?s)map \$status \$error_cache \{[^}]*"~\^\[45\]"\s+"no-store";`).MatchString(conf) {
		t.Error("/assets/ 의 4xx · 5xx 가 no-store 가 아님")
	}
}
