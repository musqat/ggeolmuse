# E2E

핵심 흐름이 살아 있는지 확인(분기 · 엣지 케이스는 단위 테스트 몫), 띄우는 법은 [Docker Compose](../../infra/compose/README.md#e2e-스택)

<details>
<summary><b>스펙</b></summary>

<br>

| 파일 | 보는 것 |
|---|---|
| `public-backtest` | 로그인 없는 백테스트, 이력 저장 차단 |
| `optimal-timing` | 최적 매도일이 매수일 뒤 |
| `backtest-ui` | 화면에서 끝까지 실행 |
| `history` | 로그인 실행 결과의 이력 저장 |
| `market-public` | 공개 시세 · 고정 시세 값 |
| `responsive` | 모바일 폭 가로 넘침 없음 |
| `trading` | 입금 → 환전 → 매수 → 보유 · 내역 → 매도, 고정 값 대조 |
| `portfolio` | 요약 · 자산 구성 · 계좌 통계 고정 값 |
| `backtest-modes` | 전략 여덟 가지 실행 |
| `backtest-settings` | 설정 초기화 · 되돌리기 · 전략 비교 칩 설정 |
| `account-lifecycle` | 가입 · 인증 전 로그인 차단 · 탈퇴 · 관리자 승격 · 강등 · 앱 밖 토큰 차단 |
| `pages` | 남은 화면 열림 |
| `compare-ui` | 종목 비교 끝까지 |
| `exchange-ui` | 입금 · 환전 뒤 잔액 · 현재 환율 |
| `idempotency` | 같은 키 한 번만 반영, 다른 금액은 422 |
| `admin-market` | 관리자 종목 화면의 탭 · 사유 칸 · 정비 칸 |
| `ai-chat` | 종목 대화 답 · 추천 설정으로 백테스트 실행 |

</details>

<br>

## 환경

- 시세 · 환율 — 고정 데이터, 값까지 대조
- AI 대화 — 가짜 OpenAI 서버
- 로그인 — API 로 한 번, 토큰 공유
- 메일 — 실제 메일을 보내지 않고 관리자가 인증 처리

<br>

## CI

- PR · master push 에서 실행, 머지 필수 검사
- 문서 · 운영 차트 · 인프라만 바뀐 PR 은 건너뜀
