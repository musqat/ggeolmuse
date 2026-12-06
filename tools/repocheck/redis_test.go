package repocheck

import (
	"path/filepath"
	"strings"
	"testing"

	"sigs.k8s.io/yaml"
)

// TestRedisClientsHaveTimeouts 는 Redis 를 쓰는 서비스가 명령 · 연결 시간 제한을 자기 설정에 두는지 본다(설정 리포에는 주소만 있음)
func TestRedisClientsHaveTimeouts(t *testing.T) {
	poms, err := filepath.Glob(filepath.Join(repoRoot(t), "backend", "*", "pom.xml"))
	if err != nil {
		t.Fatal(err)
	}
	checked := 0
	for _, pom := range poms {
		module := filepath.Base(filepath.Dir(pom))
		if !strings.Contains(readRepoFile(t, filepath.Join("backend", module, "pom.xml")), "spring-boot-starter-data-redis") {
			continue
		}
		checked++
		var config struct {
			Spring struct {
				Data struct {
					Redis struct {
						Timeout        string `json:"timeout"`
						ConnectTimeout string `json:"connect-timeout"`
					} `json:"redis"`
				} `json:"data"`
			} `json:"spring"`
		}
		rel := filepath.Join("backend", module, "src", "main", "resources", "application.yml")
		if err := yaml.Unmarshal([]byte(readRepoFile(t, rel)), &config); err != nil {
			t.Fatalf("%s: %v", rel, err)
		}
		redis := config.Spring.Data.Redis
		if redis.Timeout == "" || redis.ConnectTimeout == "" {
			t.Errorf("%s: spring.data.redis.timeout · connect-timeout 없음", rel)
		}
	}
	if checked == 0 {
		t.Fatal("Redis 를 쓰는 서비스를 찾지 못함")
	}
}
