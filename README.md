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

NYSE · NASDAQ · NYSE ARCA 상장 10,000+ 종목의 일별 가격으로 투자 전략을 검증한다.
환율 변동, 배당 재투자, 거래 수수료, 슬리피지, 양도세까지 반영해 실제 매매에 가까운 수익률을 낸다.

```
종목 · 기간 · 전략 선택
        ↓
전략 실행   단순 매수 / 적립식 / 조건부 매매 / 이동평균 교차 · 밴드 / 포트폴리오
        ↓
보정        환율(KRW↔USD) · 배당 재투자 · 수수료 · 슬리피지 · 양도세
        ↓
결과        수익률 · 자산 추이 · 전략 간 비교
```

<details>
<summary><b>결과 화면</b></summary>

<br>

<div align="center">
  <img src=".github/images/main/백테스트결과.png" alt="백테스트 결과 — AAPL 을 2020년 초에 1,000만원 사서 2026년 말까지 보유" width="800"/>
</div>

</details>

<details>
<summary><b>기능 목록</b></summary>

<br>

- **전략 여덟 가지** — 단순 · 적립식(매일 ~ N개월마다) · 조건부(하락 · 상승 때 매수) · 이동평균 교차 · 이동평균 밴드 · 포트폴리오(10종목, 리밸런싱) ·
  전략 비교 · 종목 비교
- **파는 규칙** — 익절 · 손절, 고점 대비 하락 매도, 5단계 부분 익절, 체결 시점(다음 거래일 시가 · 당일 종가) 선택
- **신호 종목** — S&P 500 · 나스닥 100 지수나 다른 종목의 이동평균 · 밴드로 매매일 결정
- **실제에 가까운 보정** — 날짜별 환율로 원화 · 달러 수익률, 배당 재투자, 수수료, 슬리피지, 해외 주식 양도세(연 250만 원 공제 · 22%, 다음 해 5월 납부 ·
  연말 공제 채우기 · 손실 상계)
- **결과** — 오늘 다 팔면 손에 쥐는 돈(세후) · 연평균 · 최대 낙폭 · 지수 대비, 수익 분해, 위험 지표(변동성 · 샤프 · 베타 · 알파), 자산 추이, 매매 통계(승률 · 손익비 · 보유 기간), 매수일별 수익률,
  이동평균 교차 기간 민감도 격자(로그인)
- **모의 매매** — 과거 날짜 매매(슬리피지 · 수수료), 보유 · 수익 흐름 · 배당 · 분할 반영, 달러 기준 위험 지표(시간가중 수익률 · 낙폭 · 샤프)
- **AI 대화** — 종목 · 시장 대화와 백테스트 설정 추천(투자 권유 · 예측 차단)

</details>

<br>

## 로컬에서 띄우기

Docker Desktop 하나로 운영 비밀값 없이 전체 스택 실행

| 화면 | 게이트웨이 | Grafana |
|---|---|---|
| http://localhost:3000 | http://localhost:8070 | http://localhost:3001 |

- 구성 — [Docker Compose](infra/compose/README.md)
- 테스트 — [테스트](#테스트)

<details>
<summary><b>키가 없을 때 · 띄우는 명령</b></summary>

<br>

외부 데이터 · OpenAI · 메일 키가 없으면 아래처럼 동작한다.

| 외부 의존 | 키가 없으면 |
|---|---|
| 시세(Yahoo) | 키가 필요 없다. E2E 스택은 jar 안 고정 시세(FQA · FQB · SPY)를 쓴다 |
| 종목 목록(AlphaVantage) | 이미지에 든 목록으로 채운다 |
| 환율(수출입은행) | 지난 환율이 비어 백테스트를 기본 환율로 계산한다 |
| 시가총액(SEC 공시) | 연락처(`SEC_USER_AGENT`)가 비면 갱신하지 않는다 |
| OpenAI | AI 대화가 꺼진다. E2E 스택은 가짜 모델 서버로 대화 · 추천까지 돈다 |
| 메일 | 로컬은 인증 메일을 건너뛴다 |
| 구글 로그인 | 쓸 수 없다. 이메일 로그인만 된다 |

**기본 스택**(실제 시세, 시가총액 상위 50종목 · 최근 2년)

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

- 서비스 사이 통신 — 결과가 바로 필요한 조회는 Feign(동기 호출), 나중 처리로 충분한 통지(체결 · 정산 · 배당)는 Kafka(비동기 이벤트)
- 설정 분리 — [ggeolmuse-config](https://github.com/musqat/ggeolmuse-config) 를 Config Server 가 읽어 배포, cron · 수집 상한 값은 재배포 없이 변경

<details>
<summary><b>구성 그림 — 서비스 · 배포와 운영</b></summary>

<br>

<img src=".github/images/infra/architecture.svg" alt="서비스 구성 — 들어오는 길 · 서비스 · 데이터" width="900"/>

<img src=".github/images/infra/aws-deploy.svg" alt="배포와 운영 — GitOps · AWS · 외부" width="900"/>

</details>

<details>
<summary><b>서비스별 하는 일</b></summary>

<br>

| 서비스 | 하는 일 |
|---|---|
| **Gateway Server** | 라우팅 · JWT 검증 · 요청 상한 · 서킷 브레이커 |
| **Config Server** | 설정 리포 |
| **User Service** | 로그인 · 가입 · 계좌 · 환전 · 정산 |
| **Trade Service** | 모의 매매 · 보유 · 포트폴리오 통계 |
| **Market Data Service** | 시세 · 배당 · 분할 · 환율 수집 |
| **Backtest Service** | 전략 시뮬레이션 |
| **Chat Service** | AI 대화 · 설정 추천([구조](backend/chat-service/README.md)) |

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
│   │   ├── monitoring/       Prometheus · Loki · Alloy · Tempo 값, 알림 대응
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

구조 테스트로 지키는 패키지 규칙

- 패키지 모양 — user 는 기능별(`domain/account` · `domain/user`), trade · market-data · backtest 는 계층별(`api` · `domain` · `infra`) · `PackageLayoutTest`
- 참조 방향 — domain → infra · common → domain · infra 참조 금지, 바깥 호출 · Kafka 발행은 `domain/port` 인터페이스 · `LayerDependencyTest`
- 지금 시각 — 주입한 `Clock` 만(trade · market-data · user) · `ClockUsageTest`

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

- 머지 조건 — 백엔드 · 프론트 · E2E 통과
- 저장소 테스트 — Flyway 로 만든 Postgres 컨테이너
- 서비스 사이 JSON — 주는 쪽 · 받는 쪽이 같이 읽는 계약 파일
- E2E — compose 전체 스택 · 고정 시세 · 가짜 OpenAI

<details>
<summary><b>검사 장치 · 커버리지</b></summary>

<br>

- 값 범위 — 체결 수량 · 가격 · 보유 수량 · 원화 잔액에 DB 검사 제약
- 계약 파일 — Kafka 이벤트 `backend/messaging/src/test/resources/contracts/events`, `backend/contracts/market-internal` · `user-internal`
- 컴파일 검사 — Error Prone · NullAway(`@NullMarked` 패키지)
- E2E — 문서 · 차트 · 인프라만 바뀐 PR 은 건너뜀, 같은 스택에 k6 스모크

- 커버리지 기준 — 업무 서비스 라인 90 · 분기 80, 공용 모듈 80 · 80, 게이트웨이 70 · 30, 미달이면 CI 실패
- 커버리지 제외 — `Q*` · `*Config` · DTO · entity · 롬복 생성 코드

| 서비스 | 라인 | 분기 |
|---|---|---|
| user | 98.0% | 90.3% |
| trade | 99.3% | 96.0% |
| backtest | 99.4% | 96.0% |
| market-data | 97.7% | 89.0% |
| gateway | 89.5% | 72.9% |
| common | 91.4% | 86.1% |
| chat | 98.2% | 91.0% |
| frontend-web | 96.1% | 92.2% |

- 한계 — market-data 외부 API 는 흉내 낸 응답 테스트(실제 API 변경 감지 밖)

</details>

<br>

## 성능

- 측정 기록 — [성능 튜닝](docs/performance-tuning.md), 수치마다 잰 조건
- 마지막 부하 측정 — 2026-12-15 읽기 · 2026-12-18 쓰기 · kubeadm 세 대

<details>
<summary><b>2026-12-18 쓰기 경로 측정</b></summary>

<br>

같은 VPC 의 c5.xlarge 에서 k6, 워커 노드 포트 → 게이트웨이 하나 → trade 둘 · user 둘. 주문(1주 사고팔기) · 같은 수의 계좌 조회 · 환전 초당 1건을
계좌 여덟에 나눠 2분.

| 초당 주문 | 매수 p95 | 매도 p95 | 보유 조회 p95 | 잔액 조회 p95 | 5xx |
|---|---|---|---|---|---|
| 6 | 136ms | 238ms | 586ms | 34ms | 0 |
| 7 | 21.6초 | 23.4초 | 20.4초 | 28ms | 767 |

- 꺾이는 곳 — trade DB 커넥션 풀(파드마다 5)이 차 커넥션 대기 한도(20초)에서 실패, user 쪽 조회는 그대로
- 정합성 — 같은 계좌 동시 매도는 산 수량을 넘기지 않고 같은 키 매수는 체결 한 줄, 무너진 뒤 대기 · 미정산 · 미발행은 모두 0 으로 회복

</details>

<details>
<summary><b>2026-12-15 부하 측정</b></summary>

<br>

같은 VPC 의 c5.xlarge 에서 k6 VU 50, 워커 노드 포트 → 게이트웨이 하나 → market-data 둘. VU 마다 클라이언트 IP 를 달리하고 정상 응답만 셈.

| 부하 | 처리량 | p95 | p99 | 10-21 k3s |
|---|---|---|---|---|
| 다섯 경로 섞어서 | 124.6 rps | 877ms | 1.10초 | 64.8 rps · 1.64초 |
| 시세 하나만 | 456.7 rps | 128ms | 162ms | 약 200 rps · 274ms |
| 일자별 OHLC 하나만 | 446.1 rps | 128ms | 161ms | 약 194 rps · 282ms |
| 전체 종목 목록 하나만 | 35.4 rps | 1.61초 | 1.85초 | 24.4 rps · 1.99초 |
| 종목 목록 한 쪽 | 177.4 rps | 348ms | 463ms | - |

- 처리량 상한 — 시세 · OHLC 는 게이트웨이 CPU 한도, 목록 · 섞어서는 market-data DB 커넥션 풀
- 10-21 시세 · OHLC 값 — 그때 요청 상한에 닿은 값일 수 있음

</details>

<br>

## 운영

- 구성 등급 — kubeadm(스팟 워커 둘) · RDS Single-AZ · 파드 안 Kafka · Redis, 관리형(EKS · Multi-AZ · MSK · ElastiCache)은 values 파일로 전환
- 가동 시간 — 평일 07:00 ~ 19:00(EventBridge), 방문 기준 07:30
- 데이터 — 활성 10,000+ 종목 수집, 상장폐지 · 제외 종목은 `active=false`

<details>
<summary><b>배포와 관측</b></summary>

<br>

- 배포 — PR 에서 고른 서비스만 빌드 → Docker Hub → 이미지 태그 갱신 → ArgoCD 동기화, 하루 GitHub Release 하나
- 되돌리기 — 서비스 · 이전 태그 선택, 설정 리포만 바뀌면 설정 내기
- 반영 확인 — 릴리스 직후 · 평일 07:40 롤아웃 · 스모크
- 관측 — Prometheus · Grafana(지표), Loki(로그), Tempo · OpenTelemetry(추적), Alertmanager → Slack
- 로컬 관측 — compose 의 Prometheus · Grafana · Tempo
- 안정성 — Resilience4j CircuitBreaker · Retry · TimeLimiter · Bulkhead, market-data 를 내렸다 올려 서킷 전이 확인

</details>

<br>

## 보안

- 입구 — Cloudflare Tunnel 만, 노드로 들어오는 포트 없음
- 인증 — Keycloak 토큰, 게이트웨이 · 서비스 모두 발급자 · 클라이언트 허용 목록 검사
- 관리자 — 토큰 권한과 DB 역할 · 정지 재확인
- 공급망 — 액션 SHA · 이미지 digest 고정, Trivy · gitleaks · CodeQL

<details>
<summary><b>세부</b></summary>

<br>

- 전송 — HTTPS 와 cloudflared 암호화 터널, NetworkPolicy 로 받는 쪽 제한, Keycloak 은 전달 헤더로 Secure 쿠키
- 토큰 — 짧은 access 수명, refresh 는 httpOnly 쿠키 · 재발급마다 교체, 이메일 인증 전 토큰 거부
- 내부 API — 서비스 토큰만, 경로마다 부를 서비스 지정([설계 결정 0003](docs/design-decisions/0003-service-tokens.md))
- 관리자 API — admin 권한과 user-service 의 DB 역할 · 정지 확인, 강등 · 정지 사용자의 남은 토큰 차단
- 기본 거부 — user 의 정한 경로 밖 요청은 마지막 체인에서 거부
- 요청 상한 — Redis 토큰 버킷, 경로 · 클라이언트 IP 별
- 본문 상한 — 게이트웨이에서 큰 요청 차단
- 응답 · 로그 — 로그인 실패는 같은 401, 반복 실패 계정 잠금, 이메일 가림, 관리자 쓰기 요청 기록
- 탈퇴 — 계좌 · 거래 · 백테스트 기록 삭제, 삭제 이벤트 · Keycloak 삭제 재시도, 남은 토큰으로 재생성 불가, AI 대화 5시간 TTL
- 브라우저 — CSP · X-Frame-Options · nosniff · Referrer-Policy
- 공급망 — Dependabot 묶음 PR(라이브러리 월 1회 · 운영 이미지 주 1회), 빌드 날짜마다 OS 패치, 서드파티 이미지 다섯은 주 1회 패치판, 고친 CRITICAL 이면 PR · 릴리스 차단, 주 1회 운영 렌더 전체 재스캔
- 운영 도구 — 관리 콘솔 · 대시보드는 Cloudflare Access 뒤, 읽기 전용 위주
- 파드 — 비root · 읽기 전용 루트 · 권한 상승 금지 · capabilities 제거
- secret — Secrets Manager → ExternalSecret, 파드마다 자기 키만 파일로, 환경변수 secret 없음
- 노드 · 네트워크 — 노드 IAM 최소 권한, 파드의 인스턴스 메타데이터 차단, 들어오는 요청 기본 거부 · 호출 쌍만 허용, business 서비스의 나가는 요청은 서비스별 포트만
- Kafka · Redis — 계정별 인증 · 권한, 비밀번호 · 시간 제한

</details>

<br>

## 만들며 겪은 것

- [문제 해결](docs/problem-solving.md) — 겪은 장애 가운데 열 건을 상황 → 원인을 찾은 과정 → 고친 것 → 재발 방지 순으로. 43건 전부는 [전체 기록](docs/problem-solving-log.md)
- [성능 튜닝](docs/performance-tuning.md) — 성능 튜닝한 기록. 수치마다 잰 조건을 함께 적었다
- [설계 결정](docs/design-decisions/README.md) — 일반적인 방식과 다르게 간 결정. 편마다 그림 · 이유 · 트레이드오프
