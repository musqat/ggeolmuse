package repocheck

import (
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"strings"
	"testing"
)

const keycloakTemplate = "infra/k8s/charts/ggeolmuse/templates/infrastructure/keycloak.yaml"

// 기동 스크립트의 realm 치환식 한 줄을 만드는 셸 함수
var ruleFunc = regexp.MustCompile(`(?ms)^\s*rule\(\) \{.*?^\s*\}$`)

// Keycloak 기동 스크립트(템플릿의 sh -c 인자)
func keycloakScript(t *testing.T) string {
	t.Helper()
	text := readRepoFile(t, filepath.FromSlash(keycloakTemplate))
	start := strings.Index(text, `command: ["sh", "-c"]`)
	if start < 0 {
		t.Fatal("keycloak.yaml 에 sh -c 기동 스크립트 없음")
	}
	end := strings.Index(text[start:], "volumeMounts:")
	if end < 0 {
		t.Fatal("keycloak.yaml 기동 스크립트 끝(volumeMounts) 없음")
	}
	return text[start : start+end]
}

// 치환이 실패하면 빈 realm 으로 뜨지 않고 멈추고, 종료 신호가 Keycloak 에 바로 감
func TestKeycloakStartScriptStopsOnErrorAndExecs(t *testing.T) {
	script := keycloakScript(t)

	mustContain(t, keycloakTemplate, script, "set -e")
	for _, line := range strings.Split(script, "\n") {
		if strings.Contains(line, "/opt/keycloak/bin/kc.sh") && !strings.HasPrefix(strings.TrimSpace(line), "exec ") {
			t.Errorf("kc.sh 를 exec 없이 띄움: %s", strings.TrimSpace(line))
		}
	}
	if regexp.MustCompile(`-e "s/[^"]*\$\((cat|v) `).MatchString(script) {
		t.Error("secret 값을 sed 인자로 넘김(프로세스 인자에 남음) — 치환식은 파일로 만들어 sed -f 로")
	}
}

// & · / · \ 가 섞인 secret 도 realm 파일에 글자 그대로 들어감
func TestKeycloakRealmRuleKeepsSecretCharacters(t *testing.T) {
	bash, err := exec.LookPath("bash")
	if err != nil {
		t.Skip("bash 없음")
	}
	rule := ruleFunc.FindString(keycloakScript(t))
	if rule == "" {
		t.Fatal("기동 스크립트에 rule() 함수 없음")
	}
	dir := t.TempDir()
	realm := filepath.Join(dir, "realm.json")
	if err := os.WriteFile(realm, []byte("{\n  \"secret\": \"${CLIENT}\",\n  \"gone\": \"${EMPTY}\"\n}\n"), 0o600); err != nil {
		t.Fatal(err)
	}
	secret := `ab&cd/ef\gh`
	// 스크립트 · secret 은 파일로(Windows 명령줄로 넘기면 역슬래시가 줄어듦)
	script := filepath.Join(dir, "rule.sh")
	body := rule + "\n" + `{ rule CLIENT "$(cat secret.txt)"; rule EMPTY ""; } > realm.sed && sed -f realm.sed realm.json` + "\n"
	for name, text := range map[string]string{script: body, filepath.Join(dir, "secret.txt"): secret} {
		if err := os.WriteFile(name, []byte(text), 0o600); err != nil {
			t.Fatal(err)
		}
	}
	cmd := exec.Command(bash, "rule.sh")
	cmd.Dir = dir
	out, err := cmd.CombinedOutput()
	if err != nil {
		t.Fatalf("치환 실패: %v\n%s", err, out)
	}
	got := string(out)
	if !strings.Contains(got, `"secret": "`+secret+`"`) {
		t.Errorf("secret %q 이 글자 그대로 들어가야 함\n%s", secret, got)
	}
	// 값이 없는 secret 줄은 지워 Keycloak 이 새로 만듦
	if strings.Contains(got, "${EMPTY}") || strings.Contains(got, `"gone"`) {
		t.Errorf("값이 없는 secret 줄이 남음\n%s", got)
	}
}
