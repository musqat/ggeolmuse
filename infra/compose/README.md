# Docker Compose

로컬 개발 · CI E2E 스택(운영 배포는 [인프라](../README.md), 클러스터는 [k8s](../k8s/README.md))

<br>

## 서비스 구성

| 서비스 | 포트 | 역할 |
|--------|------|------|
| frontend-web | 3000 | 웹 화면 |
| gateway-server | 8070 | API Gateway |
| config-server | 8888 | 중앙 설정 관리 |
| user-service | 8085 | 사용자 관리 (컨테이너 내부는 8080) |
| trade-service | 8081 | 거래 관리 |
| backtest-service | 8082 | 백테스팅 |
| market-data-service | 8083 | 시장 데이터 |
| chat-service | 8000 | AI 챗봇 (`--profile ai`) |
| keycloak | 8080 | 인증 서버 |
| redis | 6379 | 캐시 |
| postgres | - | 서비스 다섯의 DB (호스트로 열지 않음) |
| zookeeper | 2181 | Kafka 코디네이터 |
| kafka | 9092 / 9094 | 이벤트 브로커 |

- 평소 쓰는 포트 — 8070(게이트웨이)
- 고정 주소 — 게이트웨이가 부르는 서비스 · keycloak · redis, 하나만 다시 띄워도 그대로
- actuator — 관리 포트 9090, 호스트로 안 엶

### DB

- Postgres 하나에 서비스마다 DB, 운영과 같은 Flyway 마이그레이션
- 데이터는 tmpfs, `docker compose down` 이면 사라짐

### 관측성

| 서비스 | 포트 | 역할 |
|--------|------|------|
| prometheus | 9091 | 메트릭 수집 (컨테이너 내부는 9090) |
| grafana | 3001 | 대시보드 (로그인 없음) |
| tempo | - | 트레이스 저장 (호스트로 열지 않음) |

설정은 `observability/`

<br>

## E2E 스택

`docker-compose.e2e.yml` 을 얹으면 고정 시세(FQA · FQB · SPY) · 가짜 OpenAI(`ai` 프로필), CI 의 E2E 와 같은 스택
