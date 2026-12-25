# 운영 클러스터

EC2 세 대의 kubeadm 클러스터

- 노드 — 컨트롤 플레인(온디맨드) · 워커 둘(종류가 다른 스팟)
- 진입 — Cloudflare Tunnel, 노드로 들어오는 포트 없음
- 배포 — ArgoCD 가 master 의 운영 차트로 동기화
- 클러스터 밖 — RDS · Secrets Manager
- 가동 — 평일 07:00 ~ 19:00
- 로컬 — kind 3노드로 같은 구성

<br>

## 파일

| 파일 | 하는 일 |
|---|---|
| `versions.env` | 쿠버네티스 · 부품 버전 |
| `bootstrap/` | 노드 준비 · 컨트롤 플레인 · 부품 설치 · 다시 만들기 · 올리기 · 인증서, [작업 순서](bootstrap/RUNBOOK.md) |
| `addons/` | Calico · GatewayClass · 저장 클래스 값 |
| `kind/` | 로컬 · CI 3노드 올리기 · 확인 · 지우기 |
| `kubeconform.sh` | 렌더한 매니페스트 스키마 검사 |
| `argocd/` | ArgoCD Application 목록 |
| `charts/ggeolmuse` | 앱 Helm 차트 |
| `monitoring/` | 관측 값 · 알림 규칙 테스트 · 대응 문서 |
| [`../terraform/cluster`](../terraform/cluster) | EC2 · 보안 그룹 · 노드 역할 |

<br>

## 구성

| | |
|---|---|
| 컨트롤 플레인 | kubeadm · etcd, 앱 없이 |
| 네트워크 | Calico, 들어오는 요청 기본 거부 · 호출 쌍만 허용 |
| 저장소 | EBS gp3(Kafka · 모니터링) |
| 앱 레플리카 | 상태 없는 앱 · Keycloak 둘씩, PDB · 노드 분산 |
| Kafka · Redis | 하나 |

<details>
<summary><b>세부</b></summary>

<br>

- 워커 하나 정지 — 레플리카 둘인 앱은 남은 워커로, 한 대짜리 Deployment 는 옮겨 감, 한 대짜리 StatefulSet 은 대기
- 기동 — 노드 셋 동시 기동이라 자바 앱 기동 검사 여유를 길게
- 이미지 — 노드 캐시 우선, Docker Hub 읽기 전용 pull secret, 서드파티는 digest 고정
- Keycloak — 한 대씩 교체, 마이너 이상을 올릴 때만 `Recreate`. 26.8.2 부터 관리자 API 가 `kc-admin-api` 스코프를 요구해, realm 가져오기가 건너뛰는 운영 realm 은 `ggeolmuse-user-admin` 클라이언트에 그 스코프를 관리 콘솔에서 기본으로 붙임
- Kafka — 브로커와 컨트롤러를 한 대가([설계 결정 0015](../../docs/design-decisions/0015-kafka-single-kraft.md)), 클러스터 안 SASL/SCRAM, 계정별 ACL(값 파일 표와 코드 토픽을 repocheck 가 대조)
- 메타데이터 — Calico tier 정책으로 인스턴스 메타데이터 차단
- 종료 — 노드가 꺼질 때 kubelet 이 파드를 먼저 정리
- 컨트롤 플레인 장애 — 떠 있는 파드는 계속, 배포 · 변경만 멈춤
- etcd — 백업 대신 새로 만들기([설계 결정 0010](../../docs/design-decisions/0010-rebuild-control-plane.md))
- 알림 — ArgoCD 동기화 실패 · Degraded 를 Slack 으로

</details>

<br>

## 로컬 kind 3노드

- 확인 — 노드 분산 · NetworkPolicy · 게이트웨이 응답 · 워커 하나를 비웠을 때 응답
- CI — 차트 · `kind/` · 부품이 바뀐 PR 과 월요일 03:00 에 `up.sh` · `check.sh`
- 스키마 — PR 마다 `kubeconform.sh`

| | kind |
|---|---|
| 진입 | Envoy Gateway |
| 시크릿 | `up.sh` 가 무작위 값으로 |
| DB | 클러스터 안 Postgres |
| 주소 | `http://ggeolmuse.localhost:18080` |
| 모니터링 | 끔 |
