# Docker Compose

로컬 개발 · CI E2E 스택(운영 배포는 [인프라](../README.md), 클러스터는 [k8s](../k8s/README.md))

<br>

## 띄우기

```bash
bash infra/compose/local-up.sh        # .env 생성 · 빌드 · 기동, 끝에 시드 관리자 계정을 출력
bash infra/compose/local-up.sh down   # 종료
```

| 외부 의존 | 키가 없으면 |
|---|---|
| 시세(Yahoo) | 키가 필요 없음 |
| 종목 목록(AlphaVantage) | 이미지에 든 목록으로 채움 |
| 환율(수출입은행) | 기본 환율로 백테스트 계산 |
| 시가총액(SEC 공시) | 연락처(`SEC_USER_AGENT`)가 비면 갱신하지 않음 |
| OpenAI | AI 대화가 꺼짐 |
| 메일 | 로컬은 인증 메일을 건너뜀 |
| 구글 로그인 | 이메일 로그인만 됨 |

<br>

## 서비스 구성

| 서비스 | 포트 | 역할 |
|--------|------|------|
| frontend-web | 3000 | 웹 화면 |
| gateway-server | 8070 | API Gateway |
| config-server | 8888 | 중앙 설정 관리 |
| user-service | 8085 | 사용자 관리 |
| trade-service | 8081 | 거래 관리 |
| backtest-service | 8082 | 백테스팅 |
| market-data-service | 8083 | 시장 데이터 |
| chat-service | 8000 | AI 챗봇 (`--profile ai`) |
| keycloak | 8080 | 인증 서버 |
| redis | 6379 | 캐시 |
| postgres | - | 서비스 다섯의 DB |
| kafka | 9092 / 9094 | 이벤트 브로커 |
| prometheus | 9091 | 메트릭 수집 |
| grafana | 3001 | 대시보드 (로그인 없음) |
| tempo | - | 트레이스 저장 |

DB 는 서비스마다 나누고 운영과 같은 Flyway 마이그레이션을 쓴다. 데이터는 종료하면 사라진다.

<br>

## E2E 스택

`docker-compose.e2e.yml` 을 얹으면 고정 시세(FQA · FQB · SPY) · 가짜 OpenAI(`ai` 프로필), CI 의 E2E 와 같은 스택

```bash
cd infra/compose
cp -n .env.example .env
COMPOSE_FILE=docker-compose.yml:docker-compose.e2e.yml COMPOSE_PROFILES=ai docker compose up --build -d
```
