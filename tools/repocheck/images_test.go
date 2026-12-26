package repocheck

import (
	"path/filepath"
	"regexp"
	"strings"
	"testing"

	"sigs.k8s.io/yaml"
)

// 기동 검사가 있는 서비스는 readiness · liveness 를 늦추지 않음
func TestProbesDoNotWaitAgainAfterStartupProbe(t *testing.T) {
	var values map[string]any
	if err := yaml.Unmarshal([]byte(readRepoFile(t, "infra/k8s/charts/ggeolmuse/values-prod.yaml")), &values); err != nil {
		t.Fatal(err)
	}
	var walk func(path string, node any)
	walk = func(path string, node any) {
		m, ok := node.(map[string]any)
		if !ok {
			return
		}
		if probes, ok := m["probes"].(map[string]any); ok {
			if _, startup := probes["startup"]; startup {
				for _, kind := range []string{"readiness", "liveness"} {
					probe, _ := probes[kind].(map[string]any)
					if delay, ok := probe["initialDelaySeconds"].(float64); ok && delay > 30 {
						t.Errorf("%s.probes.%s.initialDelaySeconds = %v(기동 검사가 있어 30 이하)", path, kind, delay)
					}
				}
			}
		}
		for key, child := range m {
			walk(path+"."+key, child)
		}
	}
	walk("values-prod", values)
}

// 서비스 이미지는 root 가 아니고, 자바는 exec 로 신호를 받음
func TestServiceImagesRunAsNonRootUser(t *testing.T) {
	javaEntry := regexp.MustCompile(`ENTRYPOINT \["sh", "-c", "exec java `)
	for _, dir := range []string{"user-service", "trade-service", "market-data-service", "backtest-service",
		"gateway-server", "config-server", "chat-service"} {
		file := filepath.ToSlash(filepath.Join("backend", dir, "Dockerfile"))
		body := readRepoFile(t, file)
		stages := strings.Split(body, "\nFROM ")
		last := stages[len(stages)-1]
		if !strings.Contains(last, "\nUSER 10001:10001") {
			t.Errorf("%s 실행 단계에 USER 10001:10001 없음", file)
		}
		if dir != "chat-service" && !javaEntry.MatchString(last) {
			t.Errorf("%s ENTRYPOINT 가 exec java 로 시작하지 않음", file)
		}
	}
}

// 메일 토픽은 지표 · 화면 계정도 못 읽음
func TestMonitorAccountCannotReadMailTopic(t *testing.T) {
	topics := readRepoFile(t, "infra/k8s/charts/ggeolmuse/templates/infrastructure/kafka-topics.yaml")
	if !strings.Contains(topics, "--deny-principal User:monitor --operation Read --topic user.email.send --topic user.email.send.DLT") {
		t.Error("kafka-topics.yaml 에 monitor 계정의 메일 토픽 읽기 거부 없음")
	}
}

// 비밀번호 재설정은 앱 화면으로만
func TestRealmTemplateHasNoKeycloakPasswordReset(t *testing.T) {
	realm := readRepoFile(t, "infra/k8s/charts/ggeolmuse/config-files/keycloak-realm-template.json")
	if !strings.Contains(realm, `"resetPasswordAllowed": false`) {
		t.Error("realm 템플릿이 Keycloak 비밀번호 찾기를 켬")
	}
}

// 운영 realm 템플릿의 로그인 화면 클라이언트 · 운영 이미지 CSP 에 개발 주소 없음
func TestProdConfigHasNoLocalhost(t *testing.T) {
	for _, path := range []string{
		"infra/k8s/charts/ggeolmuse/config-files/keycloak-realm-template.json",
		"frontend-web/security-headers.conf",
	} {
		if strings.Contains(readRepoFile(t, path), "localhost") {
			t.Errorf("%s 에 localhost 주소", path)
		}
	}
}

// compose 프론트가 게이트웨이를 다른 출처로 부르면 그 주소를 CSP connect-src 빌드 인자로도 넘김
func TestComposeFrontendCspAllowsGateway(t *testing.T) {
	compose := readRepoFile(t, "infra/compose/docker-compose.yml")
	mustContain(t, "docker-compose.yml frontend-web", compose,
		"VITE_API_URL=http://localhost:8070/api", "CSP_CONNECT_SRC=http://localhost:8070")
	dockerfile := readRepoFile(t, "frontend-web/Dockerfile")
	mustContain(t, "frontend-web Dockerfile", dockerfile, "ARG CSP_CONNECT_SRC")
	if strings.Contains(dockerfile, "ARG CSP_CONNECT_SRC=") {
		t.Error("frontend-web Dockerfile 의 CSP_CONNECT_SRC 에 기본값(운영 이미지 CSP 에 주소가 들어감)")
	}
}

// 해시 붙은 빌드 파일은 확장자 정규식 location(no-cache)보다 먼저 걸려 1년 캐시, index.html 은 캐시 안 함
func TestNginxCachesHashedAssets(t *testing.T) {
	conf := readRepoFile(t, "frontend-web/nginx.conf")
	_, assets, found := strings.Cut(conf, "location ^~ /assets/ {")
	if !found {
		t.Fatal("nginx.conf 의 /assets/ location 에 ^~ 없음")
	}
	assets, _, _ = strings.Cut(assets, "}")
	mustContain(t, "nginx.conf /assets/", assets, "expires 1y;", "immutable", "include /etc/nginx/security-headers.conf;")
	if strings.Contains(assets, "index.html") {
		t.Error("없는 /assets/ 파일이 index.html 로 응답")
	}
	_, index, _ := strings.Cut(conf, "location = /index.html {")
	index, _, _ = strings.Cut(index, "}")
	mustContain(t, "nginx.conf index.html", index, "no-store")
}

// 프론트 소스가 읽지 않는 Keycloak 값을 이미지 · compose · 차트가 넘기지 않음
func TestFrontendGetsNoUnreadKeycloakEnv(t *testing.T) {
	for _, path := range []string{
		"frontend-web/Dockerfile",
		"infra/compose/docker-compose.yml",
		"infra/k8s/charts/ggeolmuse/templates/services/frontend-web/deployment.yaml",
	} {
		if strings.Contains(readRepoFile(t, path), "VITE_KEYCLOAK_") {
			t.Errorf("%s 에 읽는 곳 없는 VITE_KEYCLOAK_*", path)
		}
	}
}

// 서비스 코드 · 설정 리포가 읽지 않는 env 를 차트가 넣지 않음
func TestChartDoesNotPassUnreadUserEnv(t *testing.T) {
	files := map[string]string{
		"_javaDeployment.tpl": readRepoFile(t, "infra/k8s/charts/ggeolmuse/templates/_javaDeployment.tpl"),
		"values.yaml":         readRepoFile(t, "infra/k8s/charts/ggeolmuse/values.yaml"),
		"values-prod.yaml":    readRepoFile(t, "infra/k8s/charts/ggeolmuse/values-prod.yaml"),
		"values-kind.yaml":    readRepoFile(t, "infra/k8s/charts/ggeolmuse/values-kind.yaml"),
	}
	for name, body := range files {
		for _, unread := range []string{"KEYCLOAK_PUBLIC_URL", "KEYCLOAK_RESOURCE", "APP_FRONTEND_URL", "keycloakClientEnv"} {
			if strings.Contains(body, unread) {
				t.Errorf("%s 에 읽는 곳 없는 %s", name, unread)
			}
		}
	}
}

// 월간 백업은 덤프마다 목차를 읽어 보고 테이블이 없으면 올리기 전에 멈춤
func TestDbBackupReadsEachDumpBeforeUpload(t *testing.T) {
	backup := readRepoFile(t, "infra/k8s/charts/ggeolmuse/templates/infrastructure/db-backup.yaml")
	mustContain(t, "db-backup.yaml", backup, `pg_restore -l "$file"`, `grep -c ' TABLE '`)
}
