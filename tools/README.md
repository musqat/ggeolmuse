# tools

CI · 릴리스 · 운영 확인에 쓰는 Go 명령

| 명령 | 하는 일 |
|---|---|
| `cmd/release-plan` | PR 본문에서 고른 서비스와 이미지 태그로 릴리스 목록 작성 |
| `cmd/set-image-tag` | 운영 값 파일의 이미지 태그 변경 |
| `cmd/release-notes` | GitHub Release 본문 작성 |
| `cmd/netpol-check` | NetworkPolicy 가 실제 호출 쌍만 여는지 검사 |
| `cmd/keycloak-check` | realm 파일의 클라이언트 흐름 · 역할과 secret 을 받는 워크로드 검사 |
| `cmd/ci-changes` | 바뀐 폴더로 CI 가 빌드 · 테스트할 대상 선택 |
| `cmd/chat-coverage` | chat 커버리지를 최소치와 비교 |
| `cmd/error-codes` | 백엔드 예외와 오류 코드 사용 검사 |
| `cmd/image-check` | 렌더한 이미지 태그가 Docker Hub 에 있는지 검사 |
| `cmd/alert-rules-coverage` | 알림마다 대응 문서와 테스트가 있는지 검사 |
| `cmd/inhibit-check` | 알림 억제 규칙의 알림 이름 검사 |
| `cmd/app-metrics` | 알림 규칙이 읽는 지표가 앱 출력에 있는지 검사 |
| `cmd/log-stack-check` | Loki · Alloy 설정과 로그 규칙 검사 |
| `cmd/rollout-check` | 릴리스한 이미지의 반영과 공개 주소 스모크 확인 |
| `cmd/source-check` | Yahoo · SEC · 수출입은행의 응답 모양 확인(평일 아침) |
| `cmd/loki-query` | 운영 앱 로그 조회 |
| `cmd/hub-prune` | Docker Hub 의 오래된 이미지 태그 정리(주 1회) |
| `cmd/db-check` | 운영 DB 읽기 전용 조회, 백업 덤프 복원 확인 |
| `internal/release` | 봇 커밋 제목 만들기 · 읽기 |
| `internal/values` | 값 파일 읽기 · 쓰기 |
| `internal/kube` | kubeconfig 로 클러스터 클라이언트 만들기 |
| `repocheck` | 리포 설정 테스트(버전 · digest 고정, 워크플로 권한, 저장소 쿼리 규칙, 문서 링크) |
