# Chat Service

AI 종목 대화 서비스 (FastAPI + OpenAI)

## 주요 기능

- 처음 화면의 [주식 검색] 으로 종목 하나를 정하고 지표 · 추이 · 배당 · 회사 설명 · 흐름 읽기를 묻는 대화. 금리(미국 국채 10년물) · 환율 · 지수 같은 시장 이야기도 받는다
- 차트 페이지의 "AI 분석" 버튼 → 차트의 종목으로 대화 시작
- [백테스트 추천] 은 대화로 모드 · 종목 · 기간 · 금액을 모아 백테스트 화면에 채운다. 모드 · 종목이 빠지면 서버가 정한 문구로 세 번까지 되묻고, 조건을 다 채우면 한도를 쓴다. 종목은 사용자가 말한 것만 쓰고, 그때까지 못 채우면 한도 없이 끝난다. 기간 · 금액 · 세부 설정은 묻지 않고 화면 기본값이며, 지금 모드로 안 되는 부분은 가장 가까운 모드와 한 줄 안내로 준다. 실행은 사용자가 화면에서 고쳐서 한다
- 물어본 종목(종목 대화 하나에 한 번), 조건을 다 채운 추천의 모드, 지금 모드로 안 되는 부분의 분류(보조지표 · 손절 · 익절 · 나눠 팔기 · 리밸런싱 · 배당 재투자 · 레버리지 · 공매도 · 기타 가운데 모델이 고름)를 한국 날짜별로 세어 chat DB(Postgres)에 90일 둔다(노드가 꺼졌다 켜져도 남음). 관리자 통계 탭에 많은 순으로 보인다. 요청 글 · 금액 · 날짜 · 사용자는 남기지 않는다
- 질문마다 맞는 분석(스킬)을 작은 모델이 고른다. 메뉴는 없다
- 이어 묻기: 최근 3턴을 Redis 에 둔다(마지막 답부터 5시간)
- 일일 사용 한도 (사용자당 5회/일, 한국 날짜, Redis 카운터). 거절은 하루 20번까지 세지 않는다
- 막는 것은 셋: 투자 권유(사도 되는지 · 팔지) · 주가 예측 · 주식 · 시장과 상관없는 이야기. 한 종목씩, 실적/뉴스 미반영, 투자 자문 아님(면책 명시)

**의존 서비스:** Market Data Service (현재가 · 일봉 · 배당 · 환율 내부 API, 서비스 토큰), User Service (관리자 통계의 DB 관리자 확인, 서비스 토큰), Redis, Postgres(대화 통계), Keycloak (JWT 검증 · 서비스 토큰 발급)

## 구조

```
app/
  main.py   조립: 시작할 때 클라이언트를 만들어 흐름에 넣고, 끝날 때 닫는다
  api/      HTTP. 요청 · 응답 변환, 예외 → ProblemDetail, 요청 로그
  core/     흐름 · 스킬 고르기 · 답변 · 스킬 · 계산. FastAPI · OpenAI · Redis 를 모른다
  infra/    OpenAI · market-data · user-service · Redis · Postgres · Keycloak 어댑터, 트레이스 · 요청 · 모델 호출 지표 · JSON 로그
```

요청 지표는 `/metrics` 로 낸다. 이름 · 레이블이 자바 서비스(`http_server_requests_seconds`)와 같아 Grafana 서비스 대시보드에 그대로
들어간다. 헬스 체크와 지표 수집 요청은 지표 · 트레이스에 남기지 않는다.
OpenAI 호출은 종류(router · extract · answer) · 결과(ok · timeout · rate_limited · quota · error)별 수와 걸린 시간을
`chat_llm_calls_total` · `chat_llm_call_seconds` 로 낸다. 로그는 자바 서비스와 같은 칸의 JSON 한 줄이고 지금 스팬의
`trace_id` 를 실어 Grafana 에서 그 요청의 트레이스로 넘어간다.

의존 방향은 `api → core ← infra` 다. core 는 `core/ports.py` 의 Protocol 만 보고 infra 가 구현한다.
스킬을 더할 때는 `core/skills/` 에 파일 하나를 더하고 `build_skills` 에 넣는다. 스킬 고르기 프롬프트는 스킬의 이름 · 설명으로 만든다.

## 설계 포인트

**토큰 비용**
- `gpt-4o-mini` 는 스킬 고르기, `gpt-4o` 는 답에만 쓴다. 질문 하나에 AI 호출은 두 번
- 지표 · 수익률 · 배당은 서버(Python)에서 계산해 숫자만 넘긴다

**차트와 같은 숫자**
- 지표는 프론트 차트(klinecharts 9.8.12)와 같은 식 · 같은 가격(분할만 조정한 종가)으로 계산한다

**환각 방지**
- 계산한 값만 자료로 넣고, 자료에 없는 값은 없다고 답하게 한다. 자료는 시스템 메시지, 질문은 사용자 메시지로 나눠 질문에 쓴 자료 모양 줄을 자료로 읽지 않는다
- 답의 숫자는 자료의 숫자뿐이다. 사용자가 말한 숫자는 가정으로도 쓰지 않고, 앞 답의 숫자를 다음 답에 끌고 가지 않는다
- 시스템 프롬프트로 목표가 · 매수매도 단정 · 확언을 막는다

**장애**
- 시세 5초 · 스킬 고르기 5초 · 답 15초가 넘으면 실패로 끝내고 재시도하지 않는다. 게이트웨이 30초 안에 끝난다
- Redis 연결 · 응답이 2초를 넘거나 연결에 실패하면 `STORE_UNAVAILABLE` 로 끝낸다. 한도를 셀 수 없어 질문도 받지 않는다
- chat DB 가 안 되면 통계 기록은 로그만 남기고 대화 · 추천 답은 그대로, 관리자 통계는 `STORE_UNAVAILABLE`
- chat DB 표는 `app/infra/migrations` 의 번호 붙은 SQL 을 처음 DB 를 쓸 때 한 번씩 적용한다(이력 `chat_schema_history`, 레플리카가 동시에 떠도 DB 잠금으로 한 곳만)
- 시장 이야기는 금리 · 지수 둘 · 환율을 동시에 부르고, 실패한 출처만 자료 없음으로 두고 나머지로 답한다. 넷 다 실패할 때만 장애다
- 거절 · 장애 · 요청 취소면 한도 칸을 돌려준다. 데이터 부족은 거절 한도에도 세지 않는다
- 대화 시작은 하루 30번까지 받는다(시작마다 시세 조회 · 대화 저장)
- 모델 호출은 칸을 돌려받는 거절 · 데이터 부족 · 추천 되물음까지 사용자당 하루 150번까지 부른다. 추천 대화 하나는 동시에 와도 모델을 4번까지만 부른다
- Keycloak 서명 키는 5분마다 다시 받아 폐기한 키를 빼고, 받기에 실패하면 받아 둔 키로 검증한다

**처리 흐름**
```
POST /api/chat/conversations { symbol }   (JWT)
  → 형식 확인 → 하루 시작 수 → market-data 현재가로 종목 · 상장 여부 확인 → 대화 생성
  → 1년 일봉 · 배당으로 데이터 카드(현재가 · 1년 변화 · 52주 범위 · 배당 수익률, 모델 · 한도 없이, 실패한 칸만 비움)
  → { conversation_id, symbol, name, remaining, card }

POST /api/chat { conversation_id, message }   (JWT)
  → 대화 불러오기 → 한도 쓰기 → gpt-4o-mini 스킬 고르기
  → 스킬이 market-data 자료로 계산 → gpt-4o 답 + 면책 → 턴 저장
  → { answer, remaining, conversation_id, symbol, rejected }

GET /api/chat/quota   (JWT)
  → 오늘 남은 질문 수. 한도를 쓰지 않는다
  → { remaining }

POST /api/chat/recommend/start { symbol? }   (JWT)
  → 하루 시작 수 → 추천 대화 생성(형식이 맞는 종목은 미리 채움) → { dialog_id, ask, remaining }

POST /api/chat/recommend { dialog_id, message }   (JWT)
  → 대화 불러오기 → gpt-4o-mini 로 이번 말의 모드 · 종목 · 기간 · 금액 뽑기 → 지금까지 채운 칸에 합침
  → 모드 · 종목이 빠졌으면 서버 문구로 되물음(한도 안 씀, 모델 호출은 대화당 4번까지)
  → 조건을 다 채우면 한도 쓰기 → 모드와 안 되는 분류를 통계에 셈 → 대화 지움
  → 상한까지 못 채우면 한도 없이 안내로 끝내고 대화 지움
  → { dialog_id, ask, mode, symbols, start_date, end_date, amount, note, rejected, remaining }

GET /api/admin/chat/stats?days=90   (JWT, realm 역할 admin, days 1 ~ 90)
  → 최근 days 일 합계와 순위 셋(각 상위 10, 많은 순)
  → { days, conversations, recommendations, beyond_requests,
      symbols: [{ key, label, count }], modes: [...], beyond: [...] }
```

오류 본문은 자바 서비스와 같은 ProblemDetail 이고 코드는 `errorCode`, 문구는 `detail` 에 있다. `VALIDATION_ERROR`(400), `UNAUTHORIZED`(401), `ADMIN_ROLE_REQUIRED`(403), `SYMBOL_NOT_FOUND` · `CONVERSATION_NOT_FOUND`(404), `QUOTA_EXCEEDED`(429), `MARKET_UNAVAILABLE` · `AI_UNAVAILABLE` · `AUTH_UNAVAILABLE` · `STORE_UNAVAILABLE`(503), `INTERNAL_SERVER_ERROR`(500).

## 테스트

테스트 · 정적 검사 도구는 `requirements-dev.txt` 에 따로 둔다. 운영 이미지는 `requirements.txt` 만 설치한다. CI 는 chat 이 바뀐 PR 에서
`ruff check .` · `mypy`(설정은 `pyproject.toml`) 와 테스트가 통과해야 이미지를 빌드한다.

커버리지 범위는 `.coveragerc` 에 있고, CI 는 줄 90% · 분기 80% 아래면 실패한다.

## 기술 스택

Python 3.12 · FastAPI · OpenAI SDK(gpt-4o / gpt-4o-mini) · Redis · Postgres(asyncpg) · PyJWT · httpx
