# Chat Service

AI 종목 대화 · 백테스트 설정 추천(FastAPI + OpenAI)

- 종목 대화 — 지표 · 추이 · 배당 · 회사 설명, 금리 · 환율 · 지수 같은 시장 이야기
- 백테스트 추천 — 대화로 모드 · 종목 · 기간 · 금액 · 전략 칸을 모아 백테스트 화면에 채움
- 막는 것 — 투자 권유 · 주가 예측 · 주식과 상관없는 이야기
- 사용 한도 — 사용자당 하루 질문 수, 거절 · 장애면 돌려줌

<br>

## 구조

```
app/
  api/      HTTP 요청 · 응답
  core/     흐름 · 스킬 고르기 · 답변 · 계산
  infra/    OpenAI · market-data · user-service · Redis · Postgres · Keycloak 어댑터
```

의존 방향은 `api → core ← infra` 이고 core 는 FastAPI · OpenAI · Redis 를 모른다.

<br>

## 설계

- 비용 — 스킬 고르기는 작은 모델, 답은 큰 모델
- 계산은 서버 — 지표 · 수익률 · 배당은 Python 에서 계산해 숫자만 전달, 차트와 같은 식 · 같은 가격
- 환각 방지 — 계산한 값만 자료로, 답의 숫자는 자료의 숫자뿐
- 장애 — Redis 가 안 되면 질문 거절, 통계 DB 가 안 되면 대화는 그대로
- 개인정보 — 통계는 물어본 종목 · 추천 모드만 날짜별로, 질문 글 · 사용자는 남기지 않음

Java 대신 Python 을 쓴 이유는 [설계 결정 0009](../../docs/design-decisions/0009-chat-in-python.md) 에 있다.
