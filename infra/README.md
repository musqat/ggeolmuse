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

- [클러스터](k8s/README.md) · [관측](k8s/monitoring/README.md) · [운영 terraform](terraform/ops/README.md)

<br>

## 구성 등급

| 구성 | 관리형 | 지금 |
|---|---|---|
| Kubernetes | EKS | kubeadm(EC2 셋, 워커 스팟) |
| Database | RDS Multi-AZ | RDS Single-AZ |
| Cache | ElastiCache | 파드 안 Redis |
| Message Queue | MSK | 파드 안 Kafka |
| Load Balancer | ALB | Cloudflare Tunnel |

비용을 줄이려고 컨트롤 플레인 · DB · Kafka 고가용성과 자동 스케일링을 포기했다. 앱은 레플리카 둘로 워커 하나가 멈춰도 돈다.

<br>

## 배포

- PR — 빌드 · 테스트 · 커버리지, 이미지 취약점 검사, E2E
- 릴리스 — PR 에서 고른 서비스만 빌드해 Docker Hub 로, 운영 값 파일의 이미지 태그 갱신
- 동기화 — ArgoCD 가 master 의 차트를 자동 반영
- 되돌리기 — 서비스와 이전 태그를 골라 Actions 에서 실행
- 서드파티 이미지 — 주 1회 보안 패치를 얹어 다시 빌드
- terraform — PR 과 master 에서 읽기 전용 plan

<br>

## 시크릿 · 백업

- 시크릿 — Secrets Manager → External Secrets, 파드마다 자기 키만 파일로
- DB 백업 — RDS 자동 백업과 별도로 월 1회 덤프를 S3 로
