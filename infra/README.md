# 인프라 · 배포

```
Cloudflare (DNS · 프록시 · Access · 꺼짐 안내 Worker)
    │ Cloudflare Tunnel
AWS EC2 셋 — kubeadm 클러스터
    ├── 컨트롤 플레인(온디맨드)
    ├── 워커 둘(스팟)
    │     ├── cloudflared · ArgoCD · External Secrets
    │     ├── 관측: Prometheus · Grafana · AlertManager · Loki · Tempo
    │     ├── 인프라 파드: Kafka · Redis · Keycloak
    │     └── 앱 파드: gateway · config · user · trade · market-data · backtest · chat · frontend-web
    └── EBS gp3 — Kafka · 모니터링 볼륨

AWS RDS PostgreSQL(Single-AZ) · Secrets Manager · S3(월간 덤프)
```

- 클러스터 · 노드 분산 — [k8s/README.md](k8s/README.md)
- 관측 — [k8s/monitoring/README.md](k8s/monitoring/README.md)
- 운영 terraform — [terraform/ops/README.md](terraform/ops/README.md)

<br>

## 구성 등급

| 구성 | 관리형 | 지금 |
|---|---|---|
| Kubernetes | EKS | kubeadm(EC2 셋, 워커 스팟) |
| Database | RDS Multi-AZ | RDS Single-AZ |
| Cache | ElastiCache | 파드 안 Redis |
| Message Queue | MSK | 파드 안 Kafka |
| Load Balancer | ALB | Cloudflare Tunnel |

- 포기 — 컨트롤 플레인 · DB · Kafka 고가용성, 자동 스케일링
- 유지 — 마이크로서비스 · 컨테이너 · 이벤트 흐름 · 관측, 워커 하나가 멈춰도 도는 레플리카 둘

<br>

## 배포

- PR — 서비스 빌드 · 테스트 · 커버리지, 이미지 빌드 · Trivy, E2E
- 릴리스 — PR 에서 고른 서비스만 빌드 → Docker Hub → 봇이 `values-prod.yaml` 태그 커밋
- 동기화 — ArgoCD 가 master 의 차트를 자동 반영
- 서드파티 이미지 — `images/` 의 다섯(Kafka · Kafka 지표 내보내기 · Redis · Postgres · curl)에 주 1회 보안 패치를 얹은 이미지를 Docker Hub 로
- 되돌리기 — Actions 의 되돌리기 워크플로(서비스 · 이전 태그)
  - 설정과 함께 돌아가려면 설정 리포 커밋을 40자리로 같이 넣는다(`git log --format=%H`, 짧은 SHA 는 첫 단계에서 거절)
  - 설정만 되돌리려면 설정 리포에서 그 커밋을 revert 해 main 에 올린 뒤 설정 내기를 돌린다(main 의 새 커밋이 들어감)
- 운영 terraform — 바꾸는 PR 과 master(주 1회 · 직접 실행)에 읽기 전용 plan, master 의 plan 에 차이가 있으면 실패

<br>

## 값 파일 · 시크릿

| 파일 | 담는 것 |
|---|---|
| `values.yaml` | 공통(레지스트리 · 포트 · 토픽 · probe · 자원 기본값) |
| `values-prod.yaml` | 운영(도메인 · 이미지 태그 · 자원 · 레플리카 · 노드 분산 · cloudflared) |
| `values-kind.yaml` | 로컬 kind 3노드, `values-prod.yaml` 위에 덧붙임 |

- 시크릿 — Secrets Manager → External Secrets, 파드마다 자기 키만 `/etc/secrets` 파일로
- 노드 IAM — 파드의 인스턴스 메타데이터 차단(External Secrets · kube-system · DB 백업만 예외)
- 나가는 요청 — business 서비스는 DNS · 같은 네임스페이스 · 트레이스와 클러스터 밖은 서비스별 포트(RDS · 시세 · OpenAI · 메일)만
- DB 백업 — 월 1회 CronJob `db-backup`, 덤프 확인 뒤 S3(RDS 자동 백업과 별도 사본), 마지막 성공이 35일을 넘으면 알림

<br>

## ArgoCD Application

| Application | 정의 | 동기화 |
|---|---|---|
| `ggeolmuse-apps` | `k8s/argocd/root.yaml` | 자동(목록) |
| `ggeolmuse` | 앱 차트 `k8s/charts/ggeolmuse` | 자동 |
| `prometheus` · `loki` · `alloy` · `tempo` | 고정 차트 버전 + `k8s/monitoring/` 값 | 자동 |
| `metrics-server` | 고정 차트 버전 | 자동 |
| `argocd` | ArgoCD 자신 | 자동 |
