# 운영 클러스터

EC2 세 대의 kubeadm 클러스터

- 노드 — 컨트롤 플레인(온디맨드) · 워커 둘(종류가 다른 스팟)
- 진입 — Cloudflare Tunnel, 노드로 들어오는 포트 없음
- 배포 — ArgoCD 가 master 의 운영 차트로 동기화
- 네트워크 — Calico, 들어오는 요청 기본 거부 · 호출 쌍만 허용
- 레플리카 — 상태 없는 앱 · Keycloak 은 둘씩 노드에 나눠, Kafka · Redis 는 하나
- 클러스터 밖 — RDS · Secrets Manager
- 가동 — 평일 07:00 ~ 19:00

<br>

## 파일

| 파일 | 하는 일 |
|---|---|
| `bootstrap/` | 노드 준비 · 부품 설치 · 다시 만들기([작업 순서](bootstrap/RUNBOOK.md)) |
| `addons/` | Calico · GatewayClass · 저장 클래스 값 |
| `argocd/` | ArgoCD Application 목록 |
| `charts/ggeolmuse` | 앱 Helm 차트 |
| `monitoring/` | [관측](monitoring/README.md) |
| `kind/` | 로컬 · CI 3노드 |
| [`../terraform/cluster`](../terraform/cluster) | EC2 · 보안 그룹 · 노드 역할 |

<br>

## 장애가 나면

- 워커 하나 정지 — 레플리카 둘인 앱은 남은 워커에서 계속
- 컨트롤 플레인 정지 — 떠 있는 파드는 계속, 배포 · 변경만 멈춤
- 컨트롤 플레인 유실 — 백업 대신 새로 만들기([설계 결정 0010](../../docs/design-decisions/0010-rebuild-control-plane.md))
- Kafka 정지 — 한 대라 이벤트 처리가 다시 뜬 뒤로 밀림([설계 결정 0015](../../docs/design-decisions/0015-kafka-single-kraft.md))

<br>

## 로컬 kind 3노드

운영 차트를 로컬 · CI 에서 띄워 노드 분산 · NetworkPolicy · 게이트웨이 응답과 워커 하나를 비웠을 때의 응답을 확인한다.
진입은 Envoy Gateway, DB 는 클러스터 안 Postgres 로 바꾸고 모니터링은 끈다.
