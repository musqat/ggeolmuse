# 설계 결정

일반적인 방식과 다르게 간 결정만 한 편에 하나씩 적었다. 편마다 일반적인 방식(그림) · 이 프로젝트 · 이유 · 트레이드오프 ·
일반적인 방식으로 바꿀 때 · 코드 순서다.

| 번호 | 제목 |
|---|---|
| [0001](0001-account-ledger.md) | 계좌 잔액은 user-service, 체결은 trade-service 에 둔다 |
| [0002](0002-backdated-trades.md) | 과거 날짜로 체결한다 |
| [0003](0003-service-tokens.md) | 내부 API 도 서비스 토큰으로 부른다 |
| [0004](0004-e2e-gate.md) | 고정 시세 E2E 를 머지 필수 검사로 둔다 |
| [0005](0005-release-picks.md) | 릴리스할 서비스는 PR 본문에서 사람이 고른다 |
| [0006](0006-account-deletion.md) | 탈퇴는 바로 완전히 지우고, 지운 사실만 기록한다 |
| [0007](0007-public-backtest.md) | 백테스트는 로그인 없이 연다 |
| [0008](0008-weekday-hours.md) | 평일 07 ~ 19시에만 켠다 |
| [0009](0009-chat-in-python.md) | AI 대화만 Python 으로 둔다 |
| [0010](0010-rebuild-control-plane.md) | 컨트롤 플레인을 잃으면 백업에서 되돌리지 않고 새로 만든다 |
| [0011](0011-kubeadm-not-eks.md) | 컨트롤 플레인을 EKS 대신 kubeadm 으로 직접 둔다 |
| [0012](0012-spot-workers.md) | 워커 둘을 종류가 다른 스팟으로 둔다 |
| [0013](0013-cloudflare-tunnel.md) | 들어오는 길을 로드 밸런서 없이 Cloudflare Tunnel 로 둔다 |
| [0014](0014-capital-gains-simplified.md) | 백테스트 양도세는 체결일 환율과 이동평균 원가로 센다 |
