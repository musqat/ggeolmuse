package repocheck

import (
	"regexp"
	"testing"

	"github.com/musqat/ggeolmuse/tools/internal/values"
)

// 되돌리기의 설정 리포 커밋 입력 검사(셸 [[ =~ ]] 의 정규식)
var rollbackConfigCheck = regexp.MustCompile(`\[\[ "\$CONFIG" =~ (\S+) \]\]`)

// 되돌리기 입력 검사가 값 파일에 쓰는 규칙(40자리)과 같아야 짧은 SHA 가 체크아웃 · 이미지 확인 뒤에야 실패하지 않음
func TestRollbackConfigInputIsFullCommit(t *testing.T) {
	m := rollbackConfigCheck.FindStringSubmatch(workflow(t, "rollback.yml"))
	if m == nil {
		t.Fatal("rollback.yml 에 설정 리포 커밋 입력 검사 없음")
	}
	if m[1] != values.ConfigLabelPattern.String() {
		t.Errorf("rollback.yml 설정 커밋 검사 %s, 값 파일 규칙 %s 와 같아야 함", m[1], values.ConfigLabelPattern)
	}
}
