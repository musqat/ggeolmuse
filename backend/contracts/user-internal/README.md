# user 내부 API 계약

user 의 내부 API 응답을 고정한 JSON 이다. 주는 쪽과 부르는 쪽이 같은 파일을 테스트로 읽는다.

| 파일 | 경로 | 주는 쪽 테스트 | 부르는 쪽 테스트 |
|---|---|---|---|
| `admin-role.json` | `/api/internal/users/admin-role` | user `InternalUserApiContractTest` | trade · market-data · backtest `AdminRoleDto` · chat `AdminRoleClient` |
| `exchanges.json` | `/api/internal/accounts/exchanges` | 같음 | trade `ExchangeRecordDto` |
| `balance.json` | `/api/internal/accounts/{accountId}/balance` | 같음 | trade `AccountBalanceDto` |
| `dividend-settlements.json` | `/api/admin/users/dividend-settlements` | user `AdminUserControllerTest` | trade `DividendSettlementPageDto` |

응답 칸을 바꾸면 이 파일을 같이 고치고, 부르는 쪽 테스트가 깨지는지로 호출자 영향을 확인한다.
