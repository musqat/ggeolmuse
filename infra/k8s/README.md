# 운영 클러스터

운영은 EC2 세 대의 kubeadm 클러스터다(2026-11-22 단일 노드 k3s 에서 옮김).

- 컨트롤 플레인 1(t3a.medium 온디맨드) · 워커 2(r5a.large · r5.large 유지 요청 스팟, 메모리 16Gi 씩, 둘이 같이 회수되지 않게 종류를 섞음, 회수되면 멈췄다가 다시 뜸)
- 진입은 Cloudflare Tunnel 이다. cloudflared 둘이 밖으로만 연결하고 경로 규칙으로 서비스에 바로 넘겨, 노드로 들어오는 포트가 없다
- 앱은 ArgoCD 가 master 의 운영 차트(`infra/k8s/charts/ggeolmuse` 의 `values-prod.yaml`)로 맞춘다
- RDS · Secrets Manager 는 클러스터 밖이다. 시크릿은 노드 역할로 External Secrets 가 읽는다
- 평일 07:00 ~ 19:00 에만 켠다(운영 terraform 의 스케줄러)
- 로컬에서는 kind 3노드로 같은 구성을 띄워 본다

<br>

## 파일

| 파일 | 하는 일 |
|---|---|
| `versions.env` | 쿠버네티스 · 부품 버전, 파드 · 서비스 대역 |
| `bootstrap/node-prep.sh` | 노드 공통 준비(커널 설정 · containerd · kubelet · kubeadm) |
| `bootstrap/control-plane.sh` · `kubeadm-config.yaml` | 컨트롤 플레인 만들기, 워커 join 명령 출력 |
| `bootstrap/addons.sh` | 부품 설치(Calico · metrics-server, kind 면 Envoy Gateway, AWS 면 EBS CSI · External Secrets · ArgoCD) |
| `addons/` | Calico · GatewayClass · gp3 저장 클래스 값 |
| `kind/` | 로컬 · CI 3노드 올리기 · 확인 · 지우기 |
| `kubeconform.sh` | 렌더한 매니페스트를 쿠버네티스 · CRD 스키마로 검사(스키마 저장소 커밋 고정) |
| `argocd/apps` · `argocd/root.yaml` | ArgoCD 가 맞추는 Application 목록(앱 · 모니터링 셋 · ArgoCD 자신, kind 는 `values-kind.yaml` 도) |
| `charts/ggeolmuse` | 앱 Helm 차트(운영 `values-prod.yaml`, kind 는 그 위에 `values-kind.yaml`) |
| `monitoring/` | Prometheus · Loki · Tempo 값(차트마다 하나), 알림 규칙 테스트 · 알림 대응 문서 |
| [`../terraform/cluster`](../terraform/cluster) | EC2 셋 · 보안 그룹 · 노드 역할(`modules/k8s-cluster`), 운영 terraform(`../terraform/ops`)과 상태를 따로 둠 |

<br>

## 구성

| | |
|---|---|
| 컨트롤 플레인 | kubeadm · etcd, 앱은 올리지 않음(taint) |
| 네트워크 · NetworkPolicy | Calico(VXLANCrossSubnet, 같은 서브넷 안은 감싸지 않아 노드의 출발지 검사를 끔) |
| 저장소 | EBS gp3(Kafka · Zookeeper · 모니터링) |
| 앱 레플리카 | 상태 없는 앱 8개 · Keycloak 2개씩, PDB · 노드 분산(같은 버전 파드끼리 셈) |
| Kafka · Zookeeper · Redis | 1 |
| 쿠버네티스 | 1.35 |

- 파드 · 서비스 대역은 `10.42.0.0/16` · `10.43.0.0/16` 이다. Keycloak 의 신뢰 프록시 대역도 이 값이다
- 노드마다 레이블 `ggeolmuse.io/node`(control-plane · worker-a · worker-b)를 단다. 노드 준비가 EC2 이름표를 읽어 kubelet 이 등록할 때 넣는다
- 앱 네임스페이스로 들어오는 요청은 기본 거부다. 외부 요청은 cloudflared(kind 는 `envoy-gateway-system` 의 Envoy 프록시)에서 받고, Keycloak 이 여러 대면 서로
  캐시 클러스터 포트(7800 · 57800)를 연다. kind 의 Postgres 는 business 서비스 · Keycloak 에서만 받는다
- 워커 하나가 멈추면 레플리카 둘인 앱은 남은 워커의 하나로 받고, 멈춘 워커에 있던 레플리카는 그 워커가 돌아오면 거기에 다시 뜬다. Redis 같은 한 대짜리
  Deployment 는 1분 뒤 남은 워커로 옮기고, Kafka 같은 한 대짜리 StatefulSet 은 그 워커가 돌아올 때까지 기다린다
- 노드 셋이 같이 켜질 때 자바 앱 기동이 겹쳐, 자바 앱 기동 검사는 10분까지 기다린다
- 컨테이너마다 준비 · 생존 검사를 두고, 레플리카 둘 이상인 디플로이먼트마다 PDB 를 둔다(CI 가 운영 렌더로 확인)
- 이미지는 노드에 있으면 다시 받지 않는다. Docker Hub 는 Secrets Manager 의 읽기 전용 토큰(`DOCKERHUB_USERNAME` · `DOCKERHUB_TOKEN`)으로
  만든 pull secret `dockerhub` 로 받고, 서드파티 이미지는 digest 로 고정한다. 앱 이미지 태그는 릴리스마다 새 버전이다
- Keycloak 은 늘리지 않고 한 대씩 교체하고, 파드당 DB 연결은 8 까지다. Keycloak 버전을 올리는 PR 은 `infrastructure.keycloak.strategy` 를
  `Recreate` 로 바꿔 DB 마이그레이션이 옛 파드와 겹치지 않게 한다
- ArgoCD 는 Application 의 동기화 실패 · Degraded 를 운영 슬랙으로 알린다(웹훅은 ArgoCD 네임스페이스의 ExternalSecret)
- Kafka 는 클러스터 안 리스너 하나만 SASL/SCRAM-SHA-512 로 연다. 서비스 넷 · 관리(admin) · 읽기(monitor) 계정이 따로이고, 값 파일의
  `infrastructure.kafka.sasl.accounts` 표대로 토픽 작업이 ACL 을 맞춘다(표와 코드의 토픽은 repocheck 가 대조). 비밀번호는 Secrets Manager 의 `KAFKA_PASSWORD_*`
- 인스턴스 메타데이터는 `addons/imds-deny.yaml` 의 Calico tier 정책이 클러스터 전체에서 막는다. 쿠버네티스 NetworkPolicy 보다 먼저 보고,
  나머지 통신은 다음 단계(앱 차트의 NetworkPolicy)로 넘긴다
- 평일 19시 중지 · 스팟 회수로 노드가 꺼질 때 kubelet 이 파드를 60초 안에 먼저 정리한다(뒤 20초는 시스템 중요 파드 몫)
- 컨트롤 플레인이 멈춰도 떠 있는 파드는 계속 돈다. 배포 · 변경만 멈춘다
- etcd 는 백업하지 않는다. 컨트롤 플레인을 잃으면 클러스터를 새로 만들고 RDS · git · Secrets Manager 에서 상태를 다시 받는다
  ([설계 결정 0010](../../docs/design-decisions/0010-rebuild-control-plane.md))

<br>

## 로컬 kind 3노드

kind 3노드(`kind/`)로 같은 구성을 로컬에 띄워 노드 분산 · NetworkPolicy · 게이트웨이 응답 · 워커 하나를 비웠을 때의 응답을 본다.
앱 이미지는 Docker Hub 의 운영 태그를 받는다. 비우는 워커는 Kafka 데이터가 없는 쪽이다(노드 디스크라 Kafka 는 옮겨 가지 못함).

CI 의 `kind.yml` 이 차트 · `kind/` · 부품 · 버전이 바뀐 PR 과 매일 03:00 에 `up.sh` · `check.sh` 를 그대로 돌린다. 이때
`KIND_PRELOAD=1` 로 앱 이미지를 로그인한 호스트 docker 로 받아 노드에 넣고, digest 로 고정한 이미지는 `DOCKERHUB_USERNAME` ·
`DOCKERHUB_TOKEN` 으로 만든 pull secret 으로 노드가 받는다(노드가 익명으로 받는 횟수 제한 회피).
렌더한 매니페스트(기본 · 운영 · kind 값, ArgoCD 묶음, 부품)는 PR 마다 `kubeconform.sh` 가 쿠버네티스 · CRD 스키마로 검사한다.

kind 에서만 다른 값(`values-kind.yaml`)

| | kind |
|---|---|
| 진입 | Envoy Gateway(Gateway API) |
| 시크릿 | `up.sh` 가 무작위 값으로 만들어 파일(`/etc/secrets`)로 넣음 |
| DB | 클러스터 안 Postgres |
| 주소 | `http://ggeolmuse.localhost:18080` |
| 모니터링 · 트레이스 | 끔 |
| 저장소 | 노드 디스크(워커를 비우면 Kafka · Zookeeper 는 그 노드가 돌아올 때까지 안 뜸) |
