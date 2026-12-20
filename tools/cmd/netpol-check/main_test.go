package main

import (
	"strings"
	"testing"
)

// 정책(파드 선택자 · 출처 · 포트는 YAML 흐름 표기)
func np(selector, from, ports string) string {
	return "apiVersion: networking.k8s.io/v1\nkind: NetworkPolicy\nmetadata:\n  name: p\nspec:\n  podSelector:\n    matchLabels: " + selector +
		"\n  ingress:\n  - from: " + from + "\n    ports: " + ports + "\n---\n"
}

// 모든 파드를 고르고 허용 규칙이 없는 정책(policyTypes 는 YAML 흐름 표기, 비면 생략)
func deny(types string) string {
	doc := "apiVersion: networking.k8s.io/v1\nkind: NetworkPolicy\nmetadata:\n  name: default-deny\nspec:\n  podSelector: {}\n"
	if types != "" {
		doc += "  policyTypes: " + types + "\n"
	}
	return doc + "---\n"
}

// app 하나를 고르는 Egress 정책(목적지 · 포트는 YAML 흐름 표기, 트레이스를 보내는 Tempo 규칙 포함)
func egress(app, to, ports string) string {
	return egressRules(app, "  - to: "+to+"\n    ports: "+ports+"\n"+tempoRule("[{protocol: TCP, port: 4317}, {protocol: TCP, port: 4318}]"))
}

// app 하나를 고르는 Egress 정책(규칙 줄을 그대로)
func egressRules(app, rules string) string {
	return "apiVersion: networking.k8s.io/v1\nkind: NetworkPolicy\nmetadata:\n  name: egress-" + app + "\nspec:\n  podSelector:\n    matchLabels: {app: " + app +
		"}\n  policyTypes: [Egress]\n  egress:\n" + rules + "---\n"
}

// monitoring 네임스페이스로 나가는 규칙 줄
func tempoRule(ports string) string {
	return "  - to: [{namespaceSelector: {matchLabels: {name: monitoring}}}]\n    ports: " + ports + "\n"
}

// Deployment(파드 라벨 · 컨테이너 · initContainer 는 YAML 흐름 표기)
func deploy(name, labels, containers, inits string) string {
	return "apiVersion: apps/v1\nkind: Deployment\nmetadata:\n  name: " + name + "\nspec:\n  template:\n    metadata:\n      labels: " + labels +
		"\n    spec:\n      containers: " + containers + "\n      initContainers: " + inits + "\n---\n"
}

const (
	biz    = "{tier: business-service}"
	fromGw = "[{podSelector: {matchLabels: {app: gateway-server}}}]"
)

var (
	gateway  = deploy("gateway-server", "{app: gateway-server}", "[{name: app, ports: [{containerPort: 8080}]}]", "[]")
	user     = deploy("user-service", "{tier: business-service, app: user-service}", "[{name: app, ports: [{containerPort: 8081}]}]", "[]")
	keycloak = deploy("keycloak", "{app: keycloak}", "[{name: app, ports: [{containerPort: 8080}]}]", "[]")
	// 메타데이터를 뺀 밖
	outside = "[{ipBlock: {cidr: 0.0.0.0/0, except: [169.254.169.254/32]}}]"
	// 기본 거부와 게이트웨이를 여는 정책, user-service 가 밖으로 표의 포트만 여는 정책
	base = deny("[Ingress]") + np("{app: gateway-server}", "[]", "[{port: 8080}]") +
		egress("user-service", outside, "[{port: 587}, {port: 5432}]")
)

func TestRun(t *testing.T) {
	cases := []struct {
		name  string
		input string
		code  int
		want  string
	}{
		{"서비스 포트를 연 정책: 통과", base + np(biz, fromGw, "[{port: 8081}]") + gateway + user, 0, "ok    user-service 8081"},
		{"정책에 없는 서비스 포트: 실패", base + np(biz, fromGw, "[{port: 8082}]") + gateway + user, 1, "FAIL  user-service 8081 · 허용 목록에 없음"},
		{"게이트웨이에서 오는 트래픽을 여는 business 정책 없음: 실패", base + gateway + user, 1, "FAIL  게이트웨이에서 오는 트래픽을 여는 business NetworkPolicy 없음"},
		{"이름으로 적은 정책 포트: 실패", base + np(biz, fromGw, "[{port: http}]") + gateway + user, 1, "FAIL  이름으로 적은 포트 [http]"},
		{"business 워크로드 없음: 실패", base + np(biz, fromGw, "[{port: 8081}]") + gateway, 1, "FAIL  business 워크로드를 찾지 못함"},
		{"정책과 다른 게이트웨이 파드 라벨: 실패",
			base + np(biz, fromGw, "[{port: 8081}]") + deploy("edge", "{app: edge}", "[{name: app}]", "[]") + user, 1, "FAIL  게이트웨이 워크로드를 찾지 못함"},
		{"게이트웨이에 없는 출처 선택자 라벨: 막힘",
			base + np(biz, "[{podSelector: {matchLabels: {app: gateway-server, track: canary}}}]", "[{port: 8081}]") + gateway + user, 1, "여는 business NetworkPolicy 없음"},
		{"edge 네임스페이스 선택자와 묶인 출처: 막힘",
			base + np(biz, "[{namespaceSelector: {matchLabels: {name: edge}}, podSelector: {matchLabels: {app: gateway-server}}}]", "[{port: 8081}]") + gateway + user, 1, "여는 business NetworkPolicy 없음"},
		{"빈 네임스페이스 선택자: 모든 네임스페이스",
			base + np(biz, "[{namespaceSelector: {}, podSelector: {matchLabels: {app: gateway-server}}}]", "[{port: 8081}]") + gateway + user, 0, "ok    user-service 8081"},
		{"trade-service 를 고른 정책의 포트: 세지 않음",
			base + np("{tier: business-service, app: trade-service}", fromGw, "[{port: 8081}]") + np(biz, fromGw, "[{port: 8082}]") + gateway + user, 1, "FAIL  user-service 8081 · 허용 목록에 없음"},
		{"UDP 만 연 정책: TCP 포트 막힘", base + np(biz, fromGw, "[{port: 8081, protocol: UDP}]") + gateway + user, 1, "허용 목록에 없음"},
		{"endPort 범위 안: 통과", base + np(biz, fromGw, "[{port: 8000, endPort: 8100}]") + gateway + user, 0, "ok    user-service 8081"},
		{"빈 포트: 모든 포트", base + np(biz, fromGw, "[]") + gateway + user, 0, "ok    user-service 8081"},
		{"빈 출처: 모든 출처", base + np(biz, "[]", "[{port: 8081}]") + gateway + user, 0, "ok    user-service 8081"},
		{"네이티브 사이드카 포트: 대조",
			base + np(biz, fromGw, "[{port: 8081}]") + gateway +
				deploy("user-service", "{tier: business-service, app: user-service}", "[{name: app, ports: [{containerPort: 8081}]}]", "[{name: proxy, restartPolicy: Always, ports: [{containerPort: 15001}]}]"),
			1, "FAIL  user-service 15001 · 허용 목록에 없음"},
		{"끝나는 initContainer 포트: 안 봄",
			base + np(biz, fromGw, "[{port: 8081}]") + gateway +
				deploy("user-service", "{tier: business-service, app: user-service}", "[{name: app, ports: [{containerPort: 8081}]}]", "[{name: migrate, ports: [{containerPort: 9000}]}]"),
			0, "ok    user-service 8081"},

		{"기본 거부 있음: 통과", base + np(biz, fromGw, "[{port: 8081}]") + gateway + user, 0, "ok    기본 거부(Ingress)"},
		{"기본 거부 없음: 실패",
			np("{app: gateway-server}", "[]", "[{port: 8080}]") + np(biz, fromGw, "[{port: 8081}]") + gateway + user, 1,
			"FAIL  네임스페이스 기본 거부(Ingress) NetworkPolicy 없음"},
		{"policyTypes 를 비운 빈 선택자 정책: 기본 거부",
			deny("") + np("{app: gateway-server}", "[]", "[{port: 8080}]") + np(biz, fromGw, "[{port: 8081}]") +
				egress("user-service", outside, "[{port: 587}, {port: 5432}]") + gateway + user, 0, "ok    기본 거부(Ingress)"},
		{"Egress 만 막는 빈 선택자 정책: 기본 거부 아님",
			deny("[Egress]") + np("{app: gateway-server}", "[]", "[{port: 8080}]") + np(biz, fromGw, "[{port: 8081}]") + gateway + user, 1,
			"FAIL  네임스페이스 기본 거부(Ingress) NetworkPolicy 없음"},
		{"허용 규칙 있는 빈 선택자 정책: 기본 거부 아님",
			np("{}", "[]", "[]") + np(biz, fromGw, "[{port: 8081}]") + gateway + user, 1, "FAIL  네임스페이스 기본 거부(Ingress) NetworkPolicy 없음"},
		{"여는 정책 없는 인프라 워크로드: 실패",
			base + np(biz, fromGw, "[{port: 8081}]") + gateway + user + keycloak, 1, "FAIL  keycloak · 어느 포트도 여는 허용 정책 없음"},
		{"인프라 워크로드 포트 하나를 연 정책: 통과",
			base + np(biz, fromGw, "[{port: 8081}]") + np("{app: keycloak}", "[{podSelector: {matchLabels: {tier: business-service}}}]", "[{port: 8080}]") +
				gateway + user + keycloak, 0, "ok    keycloak 허용 정책"},
		{"워크로드에 없는 포트만 연 정책: 인프라 워크로드 안 열림",
			base + np(biz, fromGw, "[{port: 8081}]") + np("{app: keycloak}", "[]", "[{port: 9000}]") + gateway + user + keycloak, 1,
			"FAIL  keycloak · 어느 포트도 여는 허용 정책 없음"},
		{"포트 선언 없는 워크로드: 안 봄",
			base + np(biz, fromGw, "[{port: 8081}]") + gateway + user + deploy("worker", "{app: worker}", "[{name: app}]", "[]"), 0, "ok    user-service 8081"},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			var out strings.Builder
			code := run(strings.NewReader(c.input), &out)
			if code != c.code {
				t.Fatalf("종료 코드 %d, 기대 %d\n%s", code, c.code, out.String())
			}
			if !strings.Contains(out.String(), c.want) {
				t.Fatalf("출력에 %q 없음\n%s", c.want, out.String())
			}
		})
	}
}

// 받는 서비스를 그 호출자 파드에게만 여는 정책(출처는 app 라벨)
func calls(target string, port string, callers ...string) string {
	peers := make([]string, len(callers))
	for i, c := range callers {
		peers[i] = "{podSelector: {matchLabels: {app: " + c + "}}}"
	}
	return np("{app: "+target+"}", "["+strings.Join(peers, ", ")+"]", "[{port: "+port+"}]")
}

func TestCallPairs(t *testing.T) {
	svc := func(name, port string) string {
		return deploy(name, "{tier: business-service, app: "+name+"}", "[{name: app, ports: [{containerPort: "+port+"}]}]", "[]")
	}
	services := gateway + svc("user-service", "8080") + svc("trade-service", "8082") + svc("market-data-service", "8083") +
		svc("backtest-service", "8084") + svc("chat-service", "8000")
	fromGateway := base + np(biz, fromGw, "[{port: 8080}, {port: 8082}, {port: 8083}, {port: 8084}, {port: 8000}]")
	market := calls("market-data-service", "8083", "trade-service", "user-service", "backtest-service", "chat-service")
	user := calls("user-service", "8080", "trade-service", "market-data-service", "backtest-service", "chat-service")
	// user-service 는 base 에, 나머지 넷이 밖으로 표의 포트만 여는 정책
	out := egress("trade-service", outside, "[{port: 5432}]") + egress("backtest-service", outside, "[{port: 5432}]") +
		egress("market-data-service", outside, "[{port: 443}, {port: 5432}]") + egress("chat-service", outside, "[{port: 443}, {port: 5432}]")

	cases := []struct {
		name  string
		input string
		code  int
		want  string
	}{
		{"호출 쌍만 연 정책: 통과", fromGateway + market + user + out + services, 0, "ok    trade-service → market-data-service"},
		{"business 끼리 전부 여는 정책: 호출 쌍 밖이 열려 실패",
			fromGateway + market + user + np(biz, "[{podSelector: {matchLabels: {tier: business-service}}}]", "[]") + services, 1,
			"FAIL  chat-service → trade-service 허용(호출 쌍 밖)"},
		{"호출 쌍이 막히면 실패",
			fromGateway + market + calls("user-service", "8080", "trade-service") + services, 1,
			"FAIL  market-data-service → user-service 막힘(호출 쌍)"},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			var out strings.Builder
			code := run(strings.NewReader(c.input), &out)
			if code != c.code || !strings.Contains(out.String(), c.want) {
				t.Fatalf("종료 코드 %d(기대 %d), 출력에 %q 기대\n%s", code, c.code, c.want, out.String())
			}
		})
	}
}

func TestEgress(t *testing.T) {
	ingress := deny("[Ingress]") + np("{app: gateway-server}", "[]", "[{port: 8080}]") + np(biz, fromGw, "[{port: 8081}]") + gateway + user
	cases := []struct {
		name  string
		input string
		code  int
		want  string
	}{
		{"표의 포트만 밖으로: 통과", ingress + egress("user-service", outside, "[{port: 587}, {port: 5432}]"), 0, "ok    user-service 밖으로 [587 5432]"},
		{"Egress 정책 없음: 실패", ingress, 1, "FAIL  user-service · Egress 정책 없음(밖으로 모두 열림)"},
		{"표에 없는 443 도 밖으로: 실패", ingress + egress("user-service", outside, "[{port: 443}, {port: 587}, {port: 5432}]"), 1,
			"FAIL  user-service · 밖으로 [443 587 5432] 열림(표 [587 5432])"},
		{"메일 포트를 빠뜨림: 실패", ingress + egress("user-service", outside, "[{port: 5432}]"), 1, "FAIL  user-service · 밖으로 [5432] 열림(표 [587 5432])"},
		{"밖으로 포트를 가리지 않음: 실패", ingress + egress("user-service", outside, "[]"), 1, "FAIL  user-service · 밖으로 모든 포트 열림"},
		{"메타데이터를 빼지 않은 밖: 실패", ingress + egress("user-service", "[{ipBlock: {cidr: 0.0.0.0/0}}]", "[{port: 587}, {port: 5432}]"), 1,
			"FAIL  user-service · 인스턴스 메타데이터로 열림"},
		{"메타데이터만 막고 다 여는 정책이 같이 고름: 실패",
			ingress + egress("user-service", outside, "[{port: 587}, {port: 5432}]") +
				"apiVersion: networking.k8s.io/v1\nkind: NetworkPolicy\nmetadata:\n  name: deny-instance-metadata\nspec:\n  podSelector: {}\n  policyTypes: [Egress]\n  egress:\n  - to: " + outside + "\n---\n",
			1, "FAIL  user-service · 밖으로 모든 포트 열림"},
		{"같은 네임스페이스 · DNS 는 밖으로 세지 않음: 통과",
			ingress + egress("user-service", "[{podSelector: {}}, {namespaceSelector: {matchLabels: {kubernetes.io/metadata.name: kube-system}}}]", "[]") +
				egress("user-service", outside, "[{port: 587}, {port: 5432}]"),
			0, "ok    user-service 밖으로 [587 5432]"},
		{"Tempo 로 나가는 규칙 없음: 실패",
			ingress + egressRules("user-service", "  - to: "+outside+"\n    ports: [{port: 587}, {port: 5432}]\n"), 1,
			"FAIL  user-service · 트레이스를 보내는 monitoring 4318 막힘"},
		{"Tempo 로 gRPC 포트만: 실패",
			ingress + egressRules("user-service", "  - to: "+outside+"\n    ports: [{port: 587}, {port: 5432}]\n"+tempoRule("[{port: 4317}]")), 1,
			"FAIL  user-service · 트레이스를 보내는 monitoring 4318 막힘"},
		{"Tempo 로 UDP 4318 만: 실패",
			ingress + egressRules("user-service", "  - to: "+outside+"\n    ports: [{port: 587}, {port: 5432}]\n"+tempoRule("[{protocol: UDP, port: 4318}]")), 1,
			"FAIL  user-service · 트레이스를 보내는 monitoring 4318 막힘"},
		{"Tempo 로 포트 구간: 통과",
			ingress + egressRules("user-service", "  - to: "+outside+"\n    ports: [{port: 587}, {port: 5432}]\n"+tempoRule("[{port: 4300, endPort: 4400}]")), 0,
			"ok    user-service 밖으로 [587 5432]"},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			var out strings.Builder
			if code := run(strings.NewReader(c.input), &out); code != c.code || !strings.Contains(out.String(), c.want) {
				t.Errorf("code = %d, want %d · output:\n%s\nwant %q", code, c.code, out.String(), c.want)
			}
		})
	}
}
