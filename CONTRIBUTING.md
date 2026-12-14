# 기여 규칙

혼자 운영하는 저장소지만 사람이 바뀌어도 같은 순서로 일하게 적어 둔다. 로컬에서 띄우는 법은 [README](README.md#로컬에서-띄우기) 에 있다.

<br>

## 브랜치 · 커밋

- 브랜치는 master 에서 `type/짧은-영어` 로 딴다(`fix/dca-interval-bounds`, `feat/backtest-shares-input`)
- 커밋 제목은 `type(scope): 하는 일` 현재형이다. type 은 feat · fix · refactor · perf · test · docs · chore, scope 는 서비스 이름에서
  `-service` 를 뺀 것(`user` · `backtest` · `frontend` · `ci` · `infra`)
- 본문은 ` - ` 항목 두세 개로 무엇을 바꿨는지 적는다. 배경 · 재현 · 테스트 수는 PR 본문에 쓴다
- 테스트를 따로 가진 바뀜 하나가 커밋 하나다. 고치기 전에 실패하는 테스트를 먼저 만든다

<br>

## 테스트

| 대상 | 명령 | 필요한 것 |
|---|---|---|
| 자바 서비스 | `mvn -f backend/pom.xml -pl <모듈> -am verify` | JDK 21, Docker(Testcontainers Postgres · Kafka) |
| chat-service | `cd backend/chat-service && pytest` · `ruff check app tests` · `mypy app` | Python 3.12, Docker(통계 저장소 테스트) |
| frontend-web | `cd frontend-web && npm ci && npm test && npm run lint && npm run build` | Node 22 |
| E2E | [tests/e2e](tests/e2e/README.md) | 위 키 없는 compose 스택 |
| 저장소 검사 · 도구 | `cd tools && go test ./...` | Go |

자바는 형식 검사(spotless)가 `verify` 에 들어 있어 import 순서가 틀리면 멈춘다. `mvn -f backend/pom.xml -N spotless:apply` 로 고친다.

<br>

## PR

본문은 [템플릿](.github/pull_request_template.md)의 칸 그대로 쓴다.

- **요약** ` - ` 항목으로 무엇이 달라지는지
- **테스트** 실제로 돌린 것만 체크
- **영향받는 서비스** 코드가 바뀐 모듈

### 빌드할 서비스

master 머지는 필수 검사 셋(`ci-result` · `E2E` · `gitleaks`)이 통과한 PR 만 된다.

<br>

## 운영 terraform

`infra/terraform/ops` 에 변수를 더하면 저장소 시크릿 `TERRAFORM_TFVARS` 도 지금 변수 파일로 바꾼다. PR plan 과 주 1회 drift 검사가 이 시크릿의
값으로 돌아서, 새 변수가 빠지면 기본값으로 계산해 운영과 다르다고 실패한다.

<br>

## 되돌리기

배포한 서비스가 잘못되면 Actions 의 **되돌리기** 워크플로에서 서비스와 돌아갈 이미지 태그(Docker Hub 에 남은 것)를 고른다. 설정 리포 커밋을
함께 고르면 설정도 같이 돌아간다.

<br>

## 설계 결정

일반적인 방식과 다르게 가는 결정은 [docs/design-decisions](docs/design-decisions/README.md) 에 번호를 이어 한 편으로 적는다. 제목 아래에
`기록 YYYY-MM-DD · 상태 채택` 줄을 두고 목록 표에 한 줄 더한다. 결정을 바꾸면 옛 편의 상태를 "대체됨 → " 뒤에 대신한 편 링크를 단 꼴로 고친다. 저장소
검사가 두 가지를 본다.
