// hub-prune 은 Docker Hub 서비스 이미지 태그를 최근 keep 개와 운영 태그만 남기고 지운다(되돌리기가 옛 태그를 쓰므로 운영 태그는 늘 남김)
package main

import (
	"bytes"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"net/http"
	"net/url"
	"os"
	"slices"
	"strings"
	"time"

	"github.com/musqat/ggeolmuse/tools/internal/values"
)

type hubTag struct {
	Name        string    `json:"name"`
	LastUpdated time.Time `json:"last_updated"`
}

type client struct {
	base  string
	http  *http.Client
	token string
}

func main() {
	valuesFile := flag.String("values", "", "운영 값 파일(운영 태그를 남김)")
	keep := flag.Int("keep", 10, "서비스마다 남길 최근 태그 수")
	dryRun := flag.Bool("dry-run", false, "지울 태그만 적고 지우지 않음")
	flag.Parse()
	user, token, err := credentials()
	if err != nil {
		fail(err)
	}
	text, err := os.ReadFile(*valuesFile)
	if err != nil {
		fail(err)
	}
	prod, err := values.Find(string(text))
	if err != nil {
		fail(err)
	}
	c := client{base: "https://hub.docker.com", http: &http.Client{Timeout: 30 * time.Second}}
	if err := c.login(user, token); err != nil {
		fail(err)
	}
	services := make([]string, 0, len(prod))
	for svc := range prod {
		services = append(services, svc)
	}
	slices.Sort(services)
	for _, svc := range services {
		removed, err := c.prune("muscathan", svc, *keep, prod[svc].Tag, *dryRun)
		if err != nil {
			fail(fmt.Errorf("%s: %w", svc, err))
		}
		fmt.Printf("%s 운영 %s · 지움 %d %v\n", svc, prod[svc].Tag, len(removed), removed)
	}
}

// credentials 는 환경 변수의 Hub 사용자 이름과 지우기 권한 토큰(하나라도 비면 오류)
func credentials() (user, token string, err error) {
	user, token = os.Getenv("DOCKERHUB_USERNAME"), os.Getenv("DOCKERHUB_PRUNE_TOKEN")
	if user == "" || token == "" {
		return "", "", errors.New("DOCKERHUB_USERNAME · DOCKERHUB_PRUNE_TOKEN 없음")
	}
	return user, token, nil
}

func fail(err error) {
	fmt.Fprintln(os.Stderr, "FAIL ", err)
	os.Exit(1)
}

// pick 은 최근 올린 keep 개와 protect 를 뺀 태그(오래된 것부터)
func pick(tags []hubTag, keep int, protect string) []string {
	sorted := slices.Clone(tags)
	slices.SortFunc(sorted, func(a, b hubTag) int { return b.LastUpdated.Compare(a.LastUpdated) })
	var out []string
	for i := len(sorted) - 1; i >= keep; i-- {
		if sorted[i].Name != protect {
			out = append(out, sorted[i].Name)
		}
	}
	return out
}

// login 은 사용자 이름과 접근 토큰으로 짧게 쓰는 API 토큰을 받음
func (c *client) login(user, token string) error {
	body, _ := json.Marshal(map[string]string{"identifier": user, "secret": token})
	resp, err := c.http.Post(c.base+"/v2/auth/token", "application/json", bytes.NewReader(body))
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return fmt.Errorf("Hub 로그인 %d", resp.StatusCode)
	}
	var out struct {
		AccessToken string `json:"access_token"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&out); err != nil {
		return err
	}
	c.token = out.AccessToken
	return nil
}

func (c *client) do(method, target string) (*http.Response, error) {
	req, err := http.NewRequest(method, target, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("Authorization", "Bearer "+c.token)
	return c.http.Do(req)
}

// tags 는 저장소의 태그 전부(쪽마다 따라감)
func (c *client) tags(namespace, repo string) ([]hubTag, error) {
	var all []hubTag
	next := c.base + "/v2/namespaces/" + namespace + "/repositories/" + repo + "/tags?page_size=100"
	for next != "" {
		resp, err := c.do(http.MethodGet, next)
		if err != nil {
			return nil, err
		}
		var page struct {
			Next    string   `json:"next"`
			Results []hubTag `json:"results"`
		}
		err = json.NewDecoder(resp.Body).Decode(&page)
		resp.Body.Close()
		if resp.StatusCode != http.StatusOK {
			return nil, fmt.Errorf("태그 목록 %d", resp.StatusCode)
		}
		if err != nil {
			return nil, err
		}
		all = append(all, page.Results...)
		next = page.Next
	}
	return all, nil
}

// prune 은 고른 태그를 지우고(dry-run 이면 고르기만) 지운 이름을 줌
func (c *client) prune(namespace, repo string, keep int, protect string, dryRun bool) ([]string, error) {
	tags, err := c.tags(namespace, repo)
	if err != nil {
		return nil, err
	}
	picked := pick(tags, keep, protect)
	if dryRun {
		return picked, nil
	}
	for _, name := range picked {
		resp, err := c.do(http.MethodDelete, c.base+"/v2/repositories/"+namespace+"/"+repo+"/tags/"+url.PathEscape(name)+"/")
		if err != nil {
			return nil, err
		}
		resp.Body.Close()
		if resp.StatusCode != http.StatusNoContent && resp.StatusCode != http.StatusOK {
			return nil, fmt.Errorf("%s 지우기 %d", strings.TrimSpace(name), resp.StatusCode)
		}
	}
	return picked, nil
}
