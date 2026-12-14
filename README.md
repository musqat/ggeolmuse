# GGeolmuse

> 미국 주식 데이터로 투자 전략을 백테스팅하는 마이크로서비스 플랫폼

**Live Demo**: https://ggeolmuse.com — 평일 07:30~19:00 (KST) 에만 띄워둡니다

[![CI/CD](https://github.com/musqat/ggeolmuse/actions/workflows/ci.yml/badge.svg)](https://github.com/musqat/ggeolmuse/actions)

<div align="center">
  <img src=".github/images/main/메인페이지.png" alt="GGeolmuse 메인 화면" width="800"/>
</div>

> 야간·주말은 내려둡니다. 꺼져 있는 동안 접속하면 다음 가동 시각을
> 안내하는 페이지가 뜹니다.

<br>

## 하는 일

NYSE · NASDAQ · NYSE ARCA 상장 12,000+ 종목의 일별 가격으로 투자 전략을 검증한다.
환율 변동, 배당 재투자, 거래 수수료, 양도세까지 반영해 실제 매매에 가까운 수익률을 낸다.

```
종목 · 기간 · 전략 선택
        ↓
전략 실행   단순 매수 / 적립식 / 조건부 매매 / 이동평균 교차 · 밴드 / 포트폴리오
        ↓
보정        환율(KRW↔USD) · 배당 재투자 · 수수료 · 양도세
        ↓
결과        수익률 · 자산 추이 · 전략 간 비교
```

<details>
<summary><b>기능 목록</b></summary>

<br>

- 일별 시세(평일 아침 수집)와 과거 OHLC 데이터 제공
- 투자 전략 여덟 가지 (단순, 적립식, 조건부 매매, 이동평균 교차, 이동평균 밴드, 포트폴리오, 전략 비교, 종목 비교)
- 적립식 주기(매일 · 매주 · 매달 · N개월마다)와 첫 매수일
- 금액 대신 주식 수로 사기, 적립식 · 조건부 예산 한도
- 조건부 매매의 익절 · 손절 — 평균 단가 기준으로 전량 매도
- 이동평균 교차 — 짧은 선이 긴 선을 위로 넘으면 가진 돈 전부로 매수, 아래로 넘으면 전량 매도, 결과에 종가 · 두 이동평균선 · 교차 점 차트
- 이동평균 밴드 — 수정 종가가 N일 평균보다 정한 비율 위로 오르면 가진 돈 전부로 매수, 정한 비율 아래로 내려가면 전량 매도(기본 200일 · ±2.5%), 결과에 평균선 · 위 · 아래 선 · 매매 점 차트
- 이동평균 · 밴드의 신호 종목 — S&P 500 · 나스닥 100 지수나 다른 종목의 선으로 사고팔 날을 정하고, 매매 종목은 신호 난 날(쉬는 날이면 다음 거래일)의 그다음 거래일 시가(고르면 신호 난 날 종가)에 사고팖
- 조건부 · 이동평균 · 밴드의 고점 대비 하락 매도 — 종가가 고점에서 정한 비율만큼 내리면 보유의 정한 몫을 팔고, 이동평균 · 밴드는 다 판 뒤 새 매수 신호에서 다시 매수
- 조건부 · 이동평균 · 밴드의 부분 익절 — 종가가 평균 단가보다 단계마다 정한 수익률만큼 오르면 보유의 정한 몫을 팖(5단계까지, 단계마다 산 날부터 전부 판 날까지 한 번)
- 체결 시점 — 이동평균 · 밴드의 매매와 조건부의 고점 대비 하락 매도 · 부분 익절을 다음 거래일 시가(기본)나 신호 · 닿은 날 종가에 함(포트폴리오 이동평균 · 밴드 줄도, 마지막 거래일 신호는 체결 안 함)
- 조건부 · 이동평균 · 밴드 결과의 매매 통계 — 산 날부터 전부 판 날까지를 한 번으로 보고 승률 · 평균 익절 · 손절 · 손익비 · 연평균 거래 · 평균 보유 기간
- 포트폴리오 — 종목 10개까지 금액이나 총액 · 비율로 나누고 종목마다 한 번에 · 적립식 · 이동평균 교차 · 밴드 가운데 하나로 사고팔아 현금 하나로 평가, 매년 · 분기마다 · 매달 처음 비중으로 리밸런싱(이동평균 · 밴드 종목은 빼고), 종목마다 평균 단가 기준 익절 · 손절, 결과에 합친 자산 · 종목별 기여 · 처음과 지금 비중, 판 것이 있으면 매매 내역 · 이유별 매도 수 · 실현 손익 · 양도세
- 해외 주식 양도세(결제된 해마다 연 250만원 공제 · 22%) — 다음 해 5월 현금에서 냄(모자라면 주식을 팔아 낼지 고름), 세후 수익률과 기간 끝 전량 매도 선택, 연말 공제 채우기 · 손실 상계(기간 끝에 한 번에 판 세금과 비교)
- 환율을 반영한 원화·달러 수익률
- 배당금 자동 재투자 시뮬레이션
- 최적 매수 · 매도 시점 — 원화 주가(종가 × 그 날짜 환율) 기준
- 거래 수수료 반영. 모의 매매는 슬리피지까지
- AI 대화 — 종목 이야기와 금리 · 환율 같은 시장 이야기를 받는 챗봇(투자 권유 · 예측만 막음), 차트에서 원클릭

</details>

<br>

## 로컬에서 띄우기

Docker Desktop 하나면 운영 비밀값 없이 전체 스택이 뜬다. 화면은 http://localhost:3000, 게이트웨이는 http://localhost:8070, Grafana 는
http://localhost:3001 이다. 포트 · DB · 관측 구성은 [Docker Compose](infra/compose/README.md), 테스트 실행은 [테스트](#테스트), 기여 규칙
(브랜치 · 커밋 · PR 의 빌드할 서비스 칸)은 [CONTRIBUTING](CONTRIBUTING.md) 에 있다.

<details>
<summary><b>키가 없을 때 · 띄우는 명령</b></summary>

<br>

외부 시세 · OpenAI · 메일 키가 없으면 아래처럼 동작한다.

| 외부 의존 | 키가 없으면 |
|---|---|
| 시세(AlphaVantage · 수출입은행) | `demo` 키로 제한적으로 받는다. E2E 스택은 jar 안 고정 시세(FQA · FQB · SPY)를 쓴다 |
| OpenAI | AI 대화가 꺼진다. E2E 스택은 가짜 모델 서버로 대화 · 추천까지 돈다 |
| 메일 | 로컬은 인증 메일을 건너뛴다 |
| 구글 로그인 | 쓸 수 없다. 이메일 로그인만 된다 |

**기본 스택**(실제 시세를 demo 키로)

```bash
bash infra/compose/local-up.sh        # .env 를 .env.example 로 만들고 빌드 · 기동, 끝에 시드 관리자 계정을 출력
bash infra/compose/local-up.sh down   # 종료(DB 는 tmpfs 라 같이 사라짐)
```

**키 없이 전부**(CI 의 E2E 와 같은 스택: 고정 시세 + 가짜 OpenAI)

```bash
cd infra/compose
cp -n .env.example .env
COMPOSE_FILE=docker-compose.yml:docker-compose.e2e.yml COMPOSE_PROFILES=ai docker compose up --build -d
```

처음 빌드는 몇 분 걸린다.

</details>

<br>

## 구조

서비스 일곱 개(Java 6 + Python 1). 서비스별 독립 배포와 스케일링을 다뤄보는 것이 목적이고
**실제 운영은 EC2 세 대의 kubeadm 클러스터**다(컨트롤 플레인 1 · 워커 2).

```
                 Cloudflare Tunnel (cloudflared)
                            │
                    Gateway Server (8070)
         JWT 검증 · 라우팅 · Rate Limit · Circuit Breaker
                            │
     ┌──────────┬───────────┼───────────┬──────────┐
     ▼          ▼           ▼           ▼          ▼
   User       Trade      Backtest   Market-Data   Chat
   8080       8081        8082        8083       8000
  인증·계좌   거래·포트폴리오  전략 시뮬  시세 수집·제공  AI 분석
     │          │           │           │
     └──────────┴─────┬─────┴───────────┘
                      │
        PostgreSQL · Redis · Kafka
```

Feign 은 답이 있어야 다음 줄이 진행되는 조회에 쓰고 Kafka 는 답이 필요 없는 사후 통지에 쓴다.
설정은 Config Server 가 [ggeolmuse-config](https://github.com/musqat/ggeolmuse-config) 에서
읽어 배포한다. 코드와 분리해 둬서 cron 이나 수집 상한 같은 값은 재배포 없이 바꾼다.

<details>
<summary><b>서비스별 하는 일</b></summary>

<br>

| 서비스 | 하는 일 |
|---|---|
| **Gateway Server** | 라우팅, JWT 검증(발급자 · 발급 클라이언트 허용 목록), 경로별 요청 상한, 서킷 브레이커, CORS |
| **Config Server** | 설정 저장소를 읽어 서비스에 내려줌 |
| **User Service** | Keycloak 로그인(이메일 · 구글), 가입(가상 원화가 든 기본 계좌를 같이 만듦)과 이메일 인증, 계좌 · 입금 · 환전, 체결 · 배당 정산, 탈퇴 |
| **Trade Service** | 모의 매매(날짜를 골라 그날 가격으로 체결, 주말은 직전 거래일, 평일 휴장 · 미국 동부 오늘보다 뒤는 거절), 보유 · 배당 · 주식 분할 반영, 포트폴리오 통계 |
| **Market Data Service** | 상장 목록(Alpha Vantage), 일봉 · 배당 · 시가총액(Yahoo Finance · NASDAQ Screener, 설정으로 Alpha Vantage 전환), S&P 500 · 나스닥 100 지수, 환율(한국수출입은행), 배당 · 분할 수집 |
| **Backtest Service** | 위 기능 목록의 전략 여덟 가지 시뮬레이션 |
| **Chat Service** | AI 종목 대화(FastAPI) — [구조와 흐름](backend/chat-service/README.md) |

인프라 구성은 [infra/README.md](infra/README.md) 에 있다.

</details>

<details>
<summary><b>디렉터리</b></summary>

<br>

```
ggeolmuse/
├── backend/
│   ├── gateway-server/       API Gateway (WebFlux)
│   ├── config-server/        중앙 설정
│   ├── user-service/         인증 · 계좌
│   ├── trade-service/        거래 · 포트폴리오
│   ├── market-data-service/  시세 수집 · 제공
│   ├── backtest-service/     전략 시뮬레이션
│   ├── chat-service/         AI 종목 대화 (FastAPI)
│   ├── ggeolmuse-bom/        의존성 버전 · 빌드 설정 (부모 pom)
│   ├── ggeolmuse-common/     공통 라이브러리 (예외 · 로깅 · 유틸)
│   └── messaging/            Kafka 공통 라이브러리
├── frontend-web/         React
├── infra/
│   ├── k8s/
│   │   ├── charts/ggeolmuse/ 앱 Helm 차트
│   │   ├── argocd/           ArgoCD Application
│   │   ├── monitoring/       Prometheus · Loki · Tempo 값, 알림 대응
│   │   ├── bootstrap/        kubeadm 노드 준비 · 부품 설치
│   │   └── kind/             로컬 3노드
│   ├── terraform/
│   │   ├── ops/              운영 RDS · 스케줄러 · 알람 · 백업
│   │   └── cluster/          EC2 셋 · 보안 그룹 · 노드 역할
│   ├── cloudflare/           꺼져 있을 때 안내 페이지 (Worker)
│   └── compose/              로컬 스택
├── tests/
│   ├── e2e/              Playwright
│   └── k6/               부하 테스트 스크립트
└── tools/                CI · 릴리스 · 운영 확인 Go 명령
```

서비스 안 패키지는 두 가지다. 독립된 기능이 둘인 user-service 는 기능별(`domain/account` · `domain/user` 아래 controller · dto · entity ·
repository · service)이고, 기능 하나를 단계로 나누는 trade · market-data · backtest 는 계층별(`api/controller`, `domain/dto` · `entity` ·
`repository` · `service`)이다. 서비스마다 `PackageLayoutTest` 가 이 모양을, `LayerDependencyTest` 가 domain → infra ·
common → domain · infra 참조 금지를 지킨다. 네 서비스 모두 바깥 서비스 · Kafka 발행을 `domain/port` 인터페이스로 두어 예외가 없다.
trade · market-data 엔티티는 공개 setter 없이 의도 메서드로만 바뀌고, market-data 컨트롤러는 엔티티를 응답으로 내거나 리포지토리를 부르지 않는다.
네 서비스 모두 `service` 바로 아래는 인터페이스만 두고 구현은 `impl`, 서비스 안에서만 쓰는 도우미는 `support` 에 둔다. market-data 의 수집 스케줄 · 저장은
공급원과 상관없는 흐름 하나이고, 야후 · Alpha Vantage 패키지는 데이터를 받는 구현만 둔다(`ProviderFlowTest`).

<img src=".github/images/infra/architecture.png" alt="서비스 구성" width="850"/>

<img src=".github/images/infra/aws-deploy.png" alt="AWS 배포 구성" width="850"/>

</details>

<br>

## 기술 스택

| 영역 | 기술 |
|---|---|
| Backend | Java 21 · Spring Boot 4.2 · Spring Cloud Gateway · Spring Security |
| AI | FastAPI (Python) · OpenAI gpt-4o / gpt-4o-mini |
| Data | PostgreSQL · Redis · Kafka |
| Frontend | React · TypeScript · Vite |
| Auth | Keycloak (OAuth2 / JWT) |
| Resilience | Resilience4j — CircuitBreaker · Retry · TimeLimiter · Bulkhead |
| Infra | Kubernetes (kubeadm) · Helm · ArgoCD · Cloudflare Tunnel · Docker |
| 관측 | Prometheus · Grafana · Tempo (OpenTelemetry) · Loki |
| Test | JUnit 5 · Mockito · Testcontainers · Vitest · Playwright · k6 |

<br>

## 테스트

백엔드 **3,317 개**, 프론트 **1,846 개**, E2E **72 개**.

| 서비스 | 테스트 |
|---|---|
| market-data-service | 636 |
| user-service | 520 |
| backtest-service | 1,177 |
| trade-service | 497 |
| gateway-server | 53 |
| config-server | 5 |
| ggeolmuse-common | 102 |
| messaging | 52 |
| chat-service | 275 |
| frontend-web | 1,846 |
| E2E (Playwright) | 72 |

저장소 테스트는 Flyway 로 만든 Postgres 컨테이너에서 돌아서 로컬 `mvn test` 에도 Docker 가 필요하다. 체결 수량 · 가격 · 보유 수량 · 원화 잔액 같은
값 범위는 애플리케이션 검사와 함께 DB 검사 제약으로도 막는다.
서비스 사이 JSON 은 고정 파일로 두고 주는 쪽 · 받는 쪽이 같은 파일로 확인한다(Kafka 이벤트 `backend/messaging/src/test/resources/contracts/events`,
market-data 내부 API `backend/contracts/market-internal`, user 내부 API `backend/contracts/user-internal`).

자바 컴파일에는 Error Prone 기본 검사와 NullAway 가 붙어 오류면 빌드가 멈춘다. NullAway 는 `@NullMarked` 를 단 패키지(지금은 backtest 계산기)만
보고, 빈 값이 올 수 있는 칸 · 반환은 `@Nullable` 로 적는다. import 순서와 안 쓰는 import 는 형식 검사(spotless)가 본다.

E2E 는 CI 워크플로의 잡으로 `docker compose` 로 스택 전체를 띄우고 PR 과 `master` push 마다 돈다. 문서 · 운영 차트 · 인프라만 바뀐 PR 은 건너뛴다.
시세 · 환율은 market-data 의 고정 데이터라 외부가 흔들려도 결과가 같다.
그래서 필수 체크로 두고, 릴리스도 같은 실행의 E2E 가 성공한 뒤 끝의 잡으로 돈다. 같은 스택에 k6 스모크(짧은 부하)도 돌려 실패율 · 응답 시간 기준을 본다.

<details>
<summary><b>커버리지와 그 한계</b></summary>

<br>

자바 서비스는 `Q*` · `*Config` · DTO · entity · 롬복이 만든 코드를 뺀 값이다. 최소 커버리지는 업무 서비스가 라인 90 · 분기 80, 공용 모듈이 라인 · 분기 80, 게이트웨이가 라인 70 · 분기 30 이고,
CI 에서 그 아래면 빌드를 실패시킨다(자바 JaCoCo · chat `tools/cmd/chat-coverage` · frontend-web vitest).

| 서비스 | 라인 | 분기 |
|---|---|---|
| user | 98.4% | 88.6% |
| trade | 99.3% | 96.7% |
| backtest | 99.6% | 95.5% |
| market-data | 97.4% | 88.0% |
| gateway | 78.0% | 50.0% |
| common | 89.0% | 88.3% |
| chat | 98.1% | 90.9% |
| frontend-web | 95.3% | 90.7% |

market-data 의 외부 API 호출은 응답을 흉내 낸 테스트라 실제 API 가 바뀌는 것은 못 잡는다.

</details>

<br>

## 성능

[성능 튜닝](docs/performance-tuning.md) 에 적었다. 수치마다 잰 조건을 함께 적었다.

운영 부하는 2026-10-21 에 1.5.1 로 쟀다(단일 노드 k3s 때). 같은 VPC 의 c5.xlarge 에서 k6 VU 50 으로, Traefik → 게이트웨이 → market-data 를
그대로 거쳤다.

| 부하 | 처리량 | p95 | p99 |
|---|---|---|---|
| 다섯 경로 섞어서(웜업 뒤) | 64.8 rps | 1.64초 | 2.06초 |
| 시세 하나만 | 약 200 rps(그때 IP 당 한도) | 274ms | 321ms |
| 일자별 OHLC 하나만 | 약 194 rps(그때 IP 당 한도) | 282ms | 330ms |
| 전체 종목 목록 하나만 | 24.4 rps | 1.99초 | 2.18초 |

부하 중 게이트웨이와 market-data 가 CPU 한도(0.6 · 0.7코어)까지 찼다. 처리량의 상한은 이 한도다. 처음 걸었을 때는
게이트웨이 서킷이 열려 모두가 503 을 받았고, 그 경위는 [문제 해결](docs/problem-solving.md#3-부하-테스트에-게이트웨이-서킷이-열려-모두가-503-을-받았다) 에 있다.

<br>

## 운영

**구성 등급** — 관리형 서비스로 짜면 EKS, RDS Multi-AZ, MSK, ElastiCache 가 된다.
아키텍처는 그대로 두고 운영 등급만 낮췄다. EKS→kubeadm(EC2 셋, 워커는 스팟), RDS Multi-AZ→Single-AZ,
MSK·ElastiCache→파드 내 실행. values 파일만 바꾸면 되돌릴 수 있게 환경을 분리했다.

**데이터** — 상장 목록을 받아오면 14,000 개가 넘게 잡힌다. 상장폐지된 것은 지우지 않고
`active=false` 로 내린다. 수집 스케줄러는 `active=true` 인 12,000+ 만 갱신한다.

**가동 시간** — EventBridge Scheduler 가 노드 셋을 평일 07:00 에 켜고 19:00 에 끈다.
앱이 뜨는 데 5~10분 걸려서 방문자 기준은 07:30 이다.

<details>
<summary><b>배포와 관측</b></summary>

<br>

```
GitHub Actions          빌드 · 테스트 · Trivy 스캔(PR)
        ↓
GitHub Actions 릴리스    CI(검사 · E2E) 통과 뒤 PR 에서 체크한 서비스 가운데 바뀐 것만 push, 운영 태그 커밋, 하루에 GitHub Release 하나(최근 다섯 날)
                        (되돌리기는 서비스 · 이전 태그를 골라 같은 봇 커밋으로, 설정 리포만 바뀌면 설정 내기로 설정 커밋만)
        ↓
ArgoCD (GitOps)         Helm 차트를 추적해 동기화
        ↓
kubeadm (EC2 셋)         Cloudflare Tunnel 로 진입
```

| 도구 | 용도 |
|---|---|
| Prometheus · Grafana | 메트릭 수집과 시각화 |
| Tempo · OpenTelemetry | 분산 추적 |
| Loki | 로그 집계 |
| ArgoCD | GitOps 배포 |

로컬 `docker-compose` 로는 Prometheus · Grafana · Tempo 를 띄운다. Loki 는 클러스터에만 있다.

**안정성** — Resilience4j 로 CircuitBreaker · Retry · TimeLimiter · Bulkhead 를 걸었다.
서킷은 market-data 를 내렸다 올리며 OPEN → CLOSED 전이를 실제로 확인했다.

</details>

<br>

## 보안

<details>
<summary><b>전송 · 인증 · 요청 상한 · 응답 · 파드 · 공급망</b></summary>

<br>

**전송** — 브라우저에서 Cloudflare 까지는 HTTPS, Cloudflare 에서 클러스터까지는 cloudflared 가 밖으로 연 암호화 터널이다.
노드로 들어오는 포트는 없고, 클러스터 안에서는 cloudflared 가 서비스로 넘긴다(NetworkPolicy 로 받는 쪽을 좁힘). Keycloak 은 cloudflared 가
넘긴 전달 헤더로 https 요청을 구분해 쿠키에 Secure 속성을 넣는다.

**인증** — Keycloak 이 토큰을 발급하고, 게이트웨이가 서명 · 만료와 함께 발급자(`iss`)와 발급 클라이언트(`azp`)를 허용 목록으로 검사한다.
user · trade · market-data · backtest 도 같은 허용 목록으로 다시 검증한다. 서비스 사이 내부 API(`/api/internal/**`)는
서비스 클라이언트로 받은 토큰(realm 역할 `service`)만 받는다. access token 은 15분이다. refresh token 은 httpOnly 쿠키로 주고,
재발급할 때마다 새것으로 바꿔 옛것은 다시 쓰지 못한다.
게이트웨이와 서비스는 가입 뒤 이메일 인증 전인 사용자의 토큰(`email_verified` 가 false)을 받지 않는다.
관리자 API 는 토큰의 admin 권한과 함께 DB 역할 · 정지 여부를 보아(trade · market-data 는 user-service 내부 API 로 물음), 역할을 내리거나 정지한 사용자는 남은 토큰으로도 쓰지 못한다. 읽기만 하는 통계(chat · backtest)는 토큰의 admin 권한만 본다.

**요청 상한** — 게이트웨이가 Redis 토큰 버킷으로 경로마다 상한을 둔다. 시세 조회는 IP 당 초당 20(한꺼번에 40), 백테스트는 요청 하나에 토큰 10개라
초당 2(한꺼번에 4), 로그인 · 비밀번호 찾기는 10초에 한 번꼴(연속 세 번)이다. 버킷은 Cloudflare 가 넣은 실 클라이언트 IP(`CF-Connecting-IP`)와 경로로 나눈다.
요청은 Cloudflare 를 거쳐 터널로만 들어와서 밖에서 이 헤더를 지어 넣을 수 없다. 경로를 키에 넣은 이유와 이 헤더를 쓰는 이유는
[문제 해결](docs/problem-solving.md#2-레이트-리밋-버킷이-사용자별로-나뉘지-않았다) 에 있다.

**응답 · 로그** — 로그인 실패는 가입 여부와 상관없이 같은 401 이다([가입 여부 노출](docs/problem-solving.md#9-로그인-응답이-가입-여부를-드러냈다)).
로그인 비밀번호는 Keycloak 이 확인해서, 한 계정에 틀린 비밀번호가 10번 쌓이면 Keycloak 이 1분부터 최대 15분까지 그 계정을 잠근다.
로그의 이메일은 가린다. 관리자 쓰기 요청은 토큰 사용자(sub) · 메서드 · 경로 · 응답 코드를 한 줄로 남긴다(실패와 보안 체인이 401 · 403 으로 막은 요청은 경고).

**탈퇴** — 계좌 · 거래 · 백테스트 기록을 지운다. user-service 가 탈퇴 기록(Keycloak ID 만)을 남기고 사용자 삭제 이벤트 · Keycloak 계정 삭제를
끝날 때까지 다시 하며, trade · backtest 가 그 이벤트로 자기 데이터를 지운다. 탈퇴한 사용자의 남은 토큰으로는 계정이 다시 생기지 않는다.
AI 대화는 5시간 TTL 로 사라지고, 백업 · 이벤트 기록에는 보존 기간만큼 남는다.

**브라우저** — nginx 가 CSP · X-Frame-Options · X-Content-Type-Options(nosniff) · Referrer-Policy 를 응답에 넣는다.

**공급망** — 외부 액션은 커밋 SHA, 베이스 이미지는 digest 로 고정하고 Dependabot 이 월 1회 부 · 수 버전 묶음 PR 을 연다(주 버전은 계획해서 따로).
베이스 이미지보다 늦게 나온 OS 보안 패치는 이미지 빌드가 날짜마다 새로 받는다(같은 날 빌드는 캐시를 쓴다).
이미지는 Trivy 로 스캔해 CRITICAL · HIGH 를 GitHub Security 탭에 올리고, 고친 버전이 나온 CRITICAL 이 있으면 PR · 릴리스를 막는다
(예외는 `.trivyignore`). 운영 렌더의 모든 이미지도 주 1회 다시 스캔하고(서비스 이미지는 고친 HIGH 부터, 가져다 쓰는 이미지는 CRITICAL 이면 실패), 매니페스트 스캔은 보고만 한다. PR 커밋의 secret 은 gitleaks, 코드는 CodeQL 이 본다.

**운영 도구** — Kafka UI · Keycloak 관리 콘솔 · Grafana · ArgoCD 는 Cloudflare Access 뒤에 있어 허용한 계정만 들어간다.
Kafka UI 는 그 안에서 로그인 폼을 한 번 더 거치고, 읽기 전용이라 토픽 · 메시지 · 클러스터 설정을 바꾸지 못한다.

**파드 · secret** — 앱 파드는 공용 securityContext 로 비root(10001) · 읽기 전용 루트 · 권한 상승 금지 · capabilities 전부 제거로 돈다.
secret 은 AWS Secrets Manager 에서 ExternalSecret 으로 받아 파드마다 자기 키만 `/etc/secrets` 파일로 넣는다. 환경변수에는 secret 이 없다.
Keycloak 은 로그인 클라이언트와 사용자 관리 클라이언트(사용자 관리 권한 하나)를 나누고, 사용자 관리 클라이언트 secret 은 Keycloak 과 user-service 만 받는다.
서비스 사이 호출은 서비스마다 따로 둔 클라이언트로 하고, 내부 경로마다 부를 수 있는 서비스를 정한다([설계 결정 0003](docs/design-decisions/0003-service-tokens.md)).
탈퇴 · 정지한 사용자의 남은 access token 은 게이트웨이가 토큰 수명(15분) 동안 거부하고, 관리자 역할 확인은 결과를 30초 기억한다.
노드 IAM 역할은 시크릿 둘(앱 · Origin 인증서)의 읽기만 갖고, 클러스터의 모든 파드가 인스턴스 메타데이터(노드 역할 자격증명)에 닿지 않는다
(External Secrets · kube-system · DB 백업 작업만 예외). Kafka 는 계정마다 SCRAM 으로 접속하고 ACL 이 계정별로 쓰고 읽을 토픽을 정한다.
네임스페이스로 들어오는 요청은 기본 거부이고, 파드마다 받을 출처 · 포트만 연다. 서비스끼리는 실제 호출 쌍만 열고, Kafka 는 business 서비스 · Kafka UI · 토픽 초기화 Job 에서,
Keycloak · 설정 서버는 게이트웨이 · business 서비스와 인그레스 컨트롤러(Keycloak 만)에서 받는다.
Redis 에는 비밀번호를 걸고, 쓰는 서비스는 명령 2초 · 연결 1초 시간 제한을 둔다.

</details>

<br>

## 만들며 겪은 것

- [문제 해결](docs/problem-solving.md) — 겪은 장애 가운데 열 건을 상황 → 원인을 찾은 과정 → 고친 것 → 재발 방지 순으로. 38건 전부는 [전체 기록](docs/problem-solving-log.md)
- [성능 튜닝](docs/performance-tuning.md) — 성능 튜닝한 기록. 수치마다 잰 조건을 함께 적었다
- [설계 결정](docs/design-decisions/README.md) — 일반적인 방식과 다르게 간 결정. 편마다 그림 · 이유 · 트레이드오프
