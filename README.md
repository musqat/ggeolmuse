# GGeolmuse

> 미국 주식 데이터로 투자 전략을 백테스팅하는 마이크로서비스 플랫폼

**Live Demo** — https://ggeolmuse.com (평일 07:30 ~ 19:00 KST, 그 밖에는 안내 페이지)

[![CI/CD](https://github.com/musqat/ggeolmuse/actions/workflows/ci.yml/badge.svg)](https://github.com/musqat/ggeolmuse/actions)

<div align="center">
  <img src=".github/images/main/메인페이지.png" alt="GGeolmuse 메인 화면" width="800"/>
</div>

<br>

## 하는 일

NYSE · NASDAQ · NYSE ARCA 상장 10,000+ 종목의 일별 가격으로 투자 전략을 검증한다.
환율 변동, 배당 재투자, 거래 수수료, 슬리피지, 양도세까지 반영해 실제 매매에 가까운 수익률을 낸다.

- **백테스트** — 단순 매수 · 적립식 · 조건부 매매 · 이동평균 교차 · 밴드 · 포트폴리오, 전략 · 종목 비교
- **매도 규칙** — 익절 · 손절, 고점 대비 하락 매도, 부분 익절
- **결과** — 세후 금액, 연평균 수익률, 최대 낙폭, 지수 대비, 위험 지표, 매매 통계
- **모의 매매** — 과거 날짜로도 매매, 보유 · 배당 · 분할 · 수익 흐름
- **AI 대화** — 종목 · 시장 대화와 백테스트 설정 추천

<details>
<summary><b>결과 화면</b></summary>

<br>

<div align="center">
  <img src=".github/images/main/백테스트결과.png" alt="백테스트 결과 — AAPL 을 2020년 초에 1,000만원 사서 2026년 말까지 보유" width="800"/>
</div>

</details>

<br>

## 구조

| 서비스 | 하는 일 |
|---|---|
| [Gateway Server](backend/gateway-server) | 라우팅 · JWT 검증 · 요청 상한 · 서킷 브레이커 |
| [Config Server](backend/config-server) | 서비스 설정 배포 |
| [User Service](backend/user-service) | 로그인 · 가입 · 계좌 · 환전 · 정산 |
| [Trade Service](backend/trade-service) | 모의 매매 · 보유 · 포트폴리오 통계 |
| [Market Data Service](backend/market-data-service) | 시세 · 배당 · 분할 · 환율 수집 |
| [Backtest Service](backend/backtest-service) | 전략 시뮬레이션 |
| [Chat Service](backend/chat-service/README.md) | AI 대화 · 설정 추천 |

- 결과가 바로 필요한 조회는 Feign, 나중 처리로 충분한 체결 · 정산 · 배당 통지는 Kafka
- 운영은 EC2 세 대의 kubeadm 클러스터([인프라](infra/README.md))

<details>
<summary><b>구성 그림</b></summary>

<br>

<img src=".github/images/infra/architecture.svg" alt="서비스 구성 — 들어오는 길 · 서비스 · 데이터" width="900"/>

<img src=".github/images/infra/aws-deploy.svg" alt="배포와 운영 — GitOps · AWS · 외부" width="900"/>

</details>

<br>

## 기술 스택

| 영역 | 기술 |
|---|---|
| Backend | Java 21 · Spring Boot 4.2 · Spring Cloud Gateway · Spring Security · Resilience4j |
| AI | Python · FastAPI · OpenAI |
| Data | PostgreSQL · Redis · Kafka |
| Frontend | React · TypeScript · Vite |
| Auth | Keycloak (OAuth2 / JWT) |
| Infra | AWS · Kubernetes (kubeadm) · Helm · ArgoCD · Terraform · Cloudflare Tunnel |
| 관측 | Prometheus · Grafana · Loki · Tempo (OpenTelemetry) |
| Test | JUnit 5 · Testcontainers · Vitest · Playwright · k6 |

<br>

## 로컬에서 띄우기

Docker Desktop 만 있으면 된다. 처음 빌드는 몇 분 걸린다.

```bash
bash infra/compose/local-up.sh
```

http://localhost:3000 으로 접속한다. 포트 · 외부 API 키 · E2E 스택은 [Docker Compose](infra/compose/README.md) 에 적었다.

<br>

## 테스트

- 백엔드 · 프론트 · E2E 통과가 머지 조건
- 커버리지 기준 — 업무 서비스 · 프론트 라인 90% · 분기 80%, 미달이면 CI 실패
- DB 테스트는 실제 Postgres 컨테이너, 서비스 사이 JSON 은 양쪽이 같이 읽는 계약 파일
- [E2E](tests/e2e/README.md) 는 전체 스택에 고정 시세를 넣어 값까지 대조

<br>

## 성능

| 부하 | 결과 |
|---|---|
| 조회 다섯 경로 섞어서 | 124.6 rps · p95 877ms |
| 시세 조회 | 456.7 rps · p95 128ms |
| 주문 초당 6건 | 매수 p95 136ms · 매도 p95 238ms |

조회는 2026-12-15, 주문은 2026-12-18 에 같은 VPC 의 k6 로 쟀다. 주문은 초당 7건에서 DB 커넥션이 모자라 실패했고,
원인을 고친 뒤 다시 잰 값은 아직 없다. 조건과 병목은 [성능 튜닝](docs/performance-tuning.md) 에 적었다.

<br>

## 운영 · 보안

- 배포 — PR 에서 고른 서비스만 이미지로 빌드, ArgoCD 가 동기화
- 관측 — 지표 · 로그 · 추적을 Grafana 에서, 알림은 Slack
- 입구 — Cloudflare Tunnel 만, 노드로 들어오는 포트 없음
- 인증 — 게이트웨이와 서비스가 각각 토큰 검증, 서비스끼리는 전용 토큰
- 비밀값 — AWS Secrets Manager, 파드마다 자기 키만
- 공급망 — 이미지 · 액션 버전 고정, Trivy · gitleaks · CodeQL

<br>

## 만들며 겪은 것

- [문제 해결](docs/problem-solving.md) — 겪은 문제 열 건의 원인과 재발 방지([전체 기록](docs/problem-solving-log.md))
- [성능 튜닝](docs/performance-tuning.md) — 수치와 잰 조건
- [설계 결정](docs/design-decisions/README.md) — 일반적인 방식과 다르게 간 결정과 트레이드오프
