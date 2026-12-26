package main

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"slices"
	"testing"
	"time"
)

func tags(names ...string) []hubTag {
	base := time.Date(2026, 12, 1, 0, 0, 0, 0, time.UTC)
	out := make([]hubTag, len(names))
	for i, name := range names {
		out[i] = hubTag{Name: name, LastUpdated: base.Add(time.Duration(i) * time.Hour)}
	}
	return out
}

// 최근에 올린 keep 개와 운영 태그를 남기고 나머지를 오래된 것부터 지움
func TestPickKeepsNewestAndProdTag(t *testing.T) {
	got := pick(tags("3.0.0", "3.0.1", "3.1.0", "3.1.1", "3.2.0"), 2, "3.0.1")
	if !slices.Equal(got, []string{"3.0.0", "3.1.0"}) {
		t.Fatalf("지울 태그 %v, 기대 [3.0.0 3.1.0]", got)
	}
}

// 태그가 keep 개 이하면 아무것도 안 지움
func TestPickNothingWhenFew(t *testing.T) {
	if got := pick(tags("1.0.0", "1.0.1"), 10, "1.0.1"); len(got) != 0 {
		t.Fatalf("지울 태그 %v, 기대 없음", got)
	}
}

// 사용자 이름이나 토큰이 비면 정리를 건너뛰지 않고 오류
func TestCredentialsNeedUserAndToken(t *testing.T) {
	for _, c := range []struct {
		user, token string
		ok          bool
	}{{"u", "p", true}, {"u", "", false}, {"", "p", false}} {
		t.Setenv("DOCKERHUB_USERNAME", c.user)
		t.Setenv("DOCKERHUB_PRUNE_TOKEN", c.token)
		if _, _, err := credentials(); (err == nil) != c.ok {
			t.Errorf("사용자 %q · 토큰 %q: 오류 %v", c.user, c.token, err)
		}
	}
}

// 접근 토큰을 받아 쪽마다 태그를 모으고, 고른 태그만 지우며, dry-run 이면 지우지 않음
func TestPruneDeletesPickedTagsOnly(t *testing.T) {
	var deleted []string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch {
		case r.Method == http.MethodPost && r.URL.Path == "/v2/auth/token":
			var req map[string]string
			if json.NewDecoder(r.Body).Decode(&req) != nil || req["identifier"] != "u" || req["secret"] != "p" {
				w.WriteHeader(http.StatusUnauthorized)
				return
			}
			_ = json.NewEncoder(w).Encode(map[string]string{"access_token": "jwt"})
		case r.Method == http.MethodGet && r.URL.Path == "/v2/namespaces/muscathan/repositories/chat-service/tags":
			if r.Header.Get("Authorization") != "Bearer jwt" {
				w.WriteHeader(http.StatusUnauthorized)
				return
			}
			page := r.URL.Query().Get("page")
			body := map[string]any{"results": []map[string]string{}}
			if page == "" || page == "1" {
				body["results"] = []map[string]string{{"name": "1.0.0", "last_updated": "2026-12-01T00:00:00Z"},
					{"name": "1.1.0", "last_updated": "2026-12-02T00:00:00Z"}}
				body["next"] = "http://" + r.Host + r.URL.Path + "?page=2"
			} else {
				body["results"] = []map[string]string{{"name": "1.2.0", "last_updated": "2026-12-03T00:00:00Z"}}
			}
			_ = json.NewEncoder(w).Encode(body)
		case r.Method == http.MethodDelete:
			deleted = append(deleted, r.URL.Path)
			w.WriteHeader(http.StatusNoContent)
		default:
			w.WriteHeader(http.StatusNotFound)
		}
	}))
	defer srv.Close()

	c := client{base: srv.URL, http: srv.Client()}
	if err := c.login("u", "p"); err != nil {
		t.Fatal(err)
	}
	removed, err := c.prune("muscathan", "chat-service", 1, "1.1.0", false)
	if err != nil {
		t.Fatal(err)
	}
	if !slices.Equal(removed, []string{"1.0.0"}) || !slices.Equal(deleted, []string{"/v2/repositories/muscathan/chat-service/tags/1.0.0/"}) {
		t.Fatalf("지운 태그 %v · 요청 %v", removed, deleted)
	}
	deleted = nil
	if _, err := c.prune("muscathan", "chat-service", 1, "1.1.0", true); err != nil || len(deleted) != 0 {
		t.Fatalf("dry-run 인데 지움: %v %v", deleted, err)
	}
}
