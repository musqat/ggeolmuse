# Chat Service

AI 종목 대화 · 백테스트 설정 추천(FastAPI + OpenAI)

- 종목 대화 — 지표 · 추이 · 배당 · 회사 설명, 금리 · 환율 · 지수 같은 시장 이야기
- 백테스트 추천 — 대화로 모드 · 종목 · 기간 · 금액 · 전략 칸을 모아 백테스트 화면에 채움
- 막는 것 — 투자 권유 · 주가 예측 · 주식과 상관없는 이야기
- 사용 한도 — 사용자당 하루 질문 수, 거절 · 장애면 돌려줌
- 통계 — 물어본 종목 · 추천 모드 · 안 되는 전략 분류만 날짜별로(요청 글 · 사용자 없음)

<br>

## 구조

```
app/
  main.py   조립(클라이언트 생성 · 종료)
  api/      HTTP 요청 · 응답, 예외 → ProblemDetail
  core/     흐름 · 스킬 고르기 · 답변 · 계산(FastAPI · OpenAI · Redis 모름)
  infra/    OpenAI · market-data · user-service · Redis · Postgres · Keycloak 어댑터, 지표 · 트레이스 · JSON 로그
```

- 의존 방향 — `api → core ← infra`, core 는 `core/ports.py` 의 Protocol 만
- 스킬 추가 — `core/skills/` 에 파일 하나 + `build_skills`
- 의존 서비스 — market-data · user-service 내부 API(서비스 토큰), Redis, Postgres, Keycloak
- 관측 — `/metrics`(자바 서비스와 같은 이름), 모델 호출 결과별 지표, `trace_id` 를 실은 JSON 로그

<br>

## 설계

- 비용 — 스킬 고르기는 작은 모델, 답은 큰 모델, 질문 하나에 호출 둘
- 계산은 서버 — 지표 · 수익률 · 배당은 Python 에서 계산해 숫자만 전달, 차트와 같은 식 · 같은 가격
- 환각 방지 — 계산한 값만 자료로, 자료 · 질문 메시지 분리, 답의 숫자는 자료의 숫자뿐
- 장애 — 단계별 시간 제한 · 재시도 없음, Redis 가 안 되면 질문 거절, 통계 DB 가 안 되면 대화는 그대로
- 시장 이야기 — 출처 넷 동시 조회, 실패한 출처만 자료 없음
- 오류 본문 — 자바 서비스와 같은 ProblemDetail(`errorCode` · `detail`)

<br>

## 테스트

- 도구 — `requirements-dev.txt`(운영 이미지는 `requirements.txt` 만)
- CI — `ruff` · `mypy` · pytest, 커버리지 줄 90 · 분기 80(`.coveragerc`)

<br>

## 기술 스택

Python 3.12 · FastAPI · OpenAI SDK · Redis · Postgres(asyncpg) · PyJWT · httpx
