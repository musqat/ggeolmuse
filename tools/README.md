# tools

CI · 릴리스 · 운영 확인에 쓰는 Go 명령이다.

| 명령 | 하는 일 |
|---|---|
| `cmd/release-plan` | 릴리스할 서비스와 태그를 고른다. PR 본문 "빌드할 서비스" 에서 체크했고 운영 태그 뒤로 바뀐 서비스만 내고, 태그는 적은 버전이나 커밋 SHA 7자리 |
| `cmd/set-image-tag` | 운영 값 파일의 이미지 태그를 바꾸고 봇 커밋 제목을 낸다 |
| `cmd/release-notes` | 릴리스 뒤 운영 값 파일의 서비스 버전 전부를 이번에 바뀐 것을 표시한 GitHub Release 본문으로 찍는다 |
| `cmd/netpol-check` | NetworkPolicy 에 네임스페이스 기본 거부가 있는지, 포트가 있는 워크로드마다 여는 정책이 있는지, 게이트웨이에서 서비스 포트로 가는 길이 열려 있는지, 서비스끼리는 실제 호출 쌍만 열리는지 본다 |
| `cmd/keycloak-check` | realm 파일(두 차트의 템플릿 · compose)의 로그인 · 사용자 관리 · 호출자별 서비스 클라이언트가 가진 흐름과 역할, 렌더 결과에서 Keycloak 클라이언트 secret 을 받는 워크로드와 Keycloak 이 사용자 관리 · 서비스 클라이언트 secret 없이도 뜨는지 본다 |
| `cmd/ci-changes` | 바뀐 폴더로 CI 가 빌드 · 테스트할 대상과 E2E · kind · 인프라 검사를 돌릴지 고른다 |
| `cmd/chat-coverage` | chat 테스트의 줄 · 분기 커버리지를 최소치와 비교하고 표를 잡 요약에 남긴다 |
| `cmd/error-codes` | 백엔드 main 자바의 예외가 백엔드에 선언한 예외를 문자열 문구 없이 쓰는지, 오류 코드 enum 상수를 main 코드가 쓰는지 본다 |
| `cmd/image-check` | 렌더한 이미지 태그가 Docker Hub 에 있는지 본다 |
| `cmd/alert-rules-coverage` | 렌더한 알림 규칙마다 대응 문서 주소(`#<알림 이름 소문자>`)와 울리는 promtool 테스트가 있는지 본다 |
| `cmd/inhibit-check` | 렌더한 알림 억제 규칙이 가리키는 알림 이름이 규칙 파일에 있는지, 같은 알림이 원인과 여파에 함께 들지 않는지 본다 |
| `cmd/app-metrics` | 렌더한 알림 규칙이 읽는 앱 지표 이름 · 레이블이 앱의 `/actuator/prometheus` 출력에 있는지 본다(E2E 뒤) |
| `cmd/log-stack-check` | 렌더한 Loki · Alloy 의 설정을 그 이미지로 검사하고, 로그 규칙을 띄운 Loki 가 빠짐없이 읽는지, 규칙마다 대응 문서가 있는지 본다 |
| `cmd/rollout-check` | Deployment 마다 이미지 태그 · 준비 · 재시작 수를 보고 운영 값 파일의 태그와 대조한다. `-argocd` 를 주면 클러스터 대신 ArgoCD API 로 반영 · 상태를 기다린 뒤 공개 주소의 첫 화면 · Keycloak realm 설정 · 공개 종목 API 에 스모크 요청(운영 시간 밖 안내면 건너뛰고 `-require-open` 이면 실패, 이미지 목록에 끝난 옛 파드의 태그가 남아도 기대 태그가 있으면 반영, 뒤 릴리스가 태그를 바꿨으면 그 태그로 통과, `-revision` 을 주면 ArgoCD 가 그 커밋이나 그것을 품은 뒤 커밋을 반영했는지도 봄, 릴리스 · 되돌리기 · 설정 내기 끝과 평일 07:40 아침 다시 확인에서 씀) |
| `cmd/source-check` | Yahoo · SEC · 수출입은행이 앱이 읽는 모양으로 답하는지 실제 요청으로 본다(평일 07:10) |
| `cmd/loki-query` | 운영 Loki 의 앱 로그를 쿠버네티스 API 서버를 거쳐 읽어 줄이나 줄 수를 낸다 |
| `cmd/hub-prune` | Docker Hub 서비스 이미지 태그를 최근 10개와 운영 태그만 남기고 지운다(주 1회) |
| `cmd/db-check` | 읽기 전용 계정으로 임시 파드를 띄워 운영 DB 쿼리 결과(숫자)만 받는다. `-restore` 를 주면 S3 에서 받은 덤프를 로컬 임시 Postgres 컨테이너(네트워크 없음)에 복원해 테이블마다 덤프 · 복원 행 수를 대조하고 복원 시간을 낸다 |
| `internal/release` | 봇 커밋 제목 만들기 · 읽기 |
| `internal/values` | 값 파일 읽기 · 쓰기 |
| `internal/kube` | kubeconfig 로 클러스터 클라이언트 만들기 |
| `repocheck` | 리포 설정 테스트 — 외부 액션 커밋 고정 · 베이스 이미지 digest 고정 · 이미지 패치 날짜 · 스캔 결과 올리기 권한 · 릴리스와 terraform plan 단계의 실행 결과 · 값 파일 서드파티 이미지 digest 고정 · 저장소 쿼리는 QueryDSL · 네이티브 잠금 하나만 `@Query` · Dependabot 묶음(opentelemetry 함께 · maven 빌드 이미지 JDK 버전 고정) · 공개 문서의 상대 링크 · 앵커와 설계 결정 목록 |
