# 설계 결정 0013 — 들어오는 길을 로드 밸런서 없이 Cloudflare Tunnel 로 둔다

기록 2026-11-30 · 상태 채택

## 일반적인 방식

클러스터 앞에 로드 밸런서(NLB · ALB)를 두고, 그 뒤 인그레스 컨트롤러가 경로별로 서비스에 나눈다. 로드 밸런서와 노드 보안 그룹에
443 을 열고, 도메인은 로드 밸런서 주소를 가리킨다.

![들어오는 길 — 일반적인 방식과 이 프로젝트](images/0013-cloudflare-tunnel.svg)

## 이 프로젝트

클러스터 안의 cloudflared 파드 둘(워커마다 하나)이 Cloudflare 로 밖으로만 연결하고, 들어온 요청을 경로 규칙대로 서비스에 바로 넘긴다.

| 경로 | 서비스 |
|---|---|
| `/api` | gateway-server |
| `/auth` | keycloak |
| `/kafka-ui` | kafka-ui(운영은 꺼 둠, 켤 때 경로도 함께 더함) |
| `/` | frontend-web |
| 하위 도메인 argocd · grafana | 각 서비스 |

- 노드 보안 그룹에 밖에서 들어오는 포트가 없다. 노드끼리와 RDS 로 가는 것만 연다
- 경로 규칙은 차트 값이고, Tunnel 자격은 Secrets Manager 에서 External Secrets 가 받는다
- Cloudflare 엣지 ↔ cloudflared 구간은 Tunnel 이 암호화하고, 클러스터 안은 HTTP 다
- 노드가 꺼져 cloudflared 가 없으면 Cloudflare 가 530 을 내고, Cloudflare Worker 가 운영 시간 안내로 바꿔 준다

## 이유

- 로드 밸런서는 시간 요금이 붙고 꺼 둘 수 없어, 노드를 끈 밤 · 주말에도 요금이 든다([설계 결정 0008](0008-weekday-hours.md))
- 인그레스 컨트롤러 파드가 빠진다. 경로 규칙이 접두어 넷과 하위 도메인 둘뿐이라 cloudflared 규칙으로 충분하다
- 밖에서 닿는 포트가 없어 노드 주소가 알려져도 직접 들어올 수 없다

## 트레이드오프

- 진입이 Cloudflare 에 묶인다. Cloudflare 나 Tunnel 이 멈추면 사이트도 멈춘다
- cloudflared 가 요청 경로의 한 단계가 된다. 두 대라 하나가 멈춰도 이어진다
- 경로 규칙이 접두어 · 호스트뿐이라 가중치 배포 · 헤더 기준 나누기 같은 인그레스 기능이 없다
- 클러스터 안이 HTTP 라 서비스 사이 암호화는 없다
- 요청 한도의 IP 는 cloudflared 가 실어 주는 `CF-Connecting-IP` 를 믿는다. 노드에 밖에서 들어오는 포트가 없어, 밖에서는 cloudflared 를
  거치지 않고 게이트웨이에 닿을 수 없다

## 일반적인 방식으로 바꿀 때

- Cloudflare 밖에서 들어오는 길이 필요하거나 인그레스 기능이 필요할 때 — NLB + Envoy Gateway. 로컬 kind 클러스터는 이미 Envoy Gateway 로
  들어온다
- 24시간 운영으로 바꿀 때 — 로드 밸런서의 꺼 둘 수 없는 요금이 문제가 되지 않는다

## 코드

- cloudflared: [cloudflared.yaml](../../infra/k8s/charts/ggeolmuse/templates/cloudflared.yaml) ·
  [values-prod.yaml](../../infra/k8s/charts/ggeolmuse/values-prod.yaml)(`cloudflared` · `ingress.hosts` · `ingress.subdomains`)
- 들어오는 쪽 정책: [networkpolicy.yaml](../../infra/k8s/charts/ggeolmuse/templates/networkpolicy.yaml)
- 노드 보안 그룹: [main.tf](../../infra/terraform/cluster/modules/k8s-cluster/main.tf)
- 요청 한도 IP: [RateLimiterConfig.java](../../backend/gateway-server/src/main/java/com/muscat/gateway/config/RateLimiterConfig.java)
- 꺼진 시간 안내: [worker.js](../../infra/cloudflare/offline-notice/worker.js)
- kind 진입: [addons.sh](../../infra/k8s/bootstrap/addons.sh)
