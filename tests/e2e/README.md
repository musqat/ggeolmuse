# E2E

핵심 흐름이 살아 있는지 확인(분기 · 엣지 케이스는 단위 테스트 몫)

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

## 정해 둔 것

- 로그인 — UI 없이 API 로 한 번, 토큰 파일 공유
- 시세 · 환율 — market-data `fixed-quotes` 프로필의 고정 데이터(FQA · FQB · SPY, 2023-07-03 ~ 2025-06-30), 값까지 대조
- AI 대화 — `ai` 프로필의 가짜 OpenAI(`fake-openai/server.py`)
- 설정 리포 — 실행마다 커밋 하나로 고정
- 기동 대기 — 고정 종목 셋의 가격이 다 생길 때까지, 그동안 게이트웨이 우회
- 회귀 테스트 — 옛 코드로 되돌려 실패 확인
- 메일 — 실제 메일 경로 사용 안 함, 인증은 관리자가 처리

<br>

## CI

- 실행 — PR · master push 의 `E2E` 잡, 머지 필수 검사
- 건너뜀 — 문서 · 운영 차트 · 인프라만 바뀐 PR
- 시크릿 — 필요 없음(`.env.example` 기본값)
- 실패 시 — 컨테이너 로그 · 게이트웨이 서킷 상태 출력
- 선택자 — 실제로 쓰는 `data-testid` 만
