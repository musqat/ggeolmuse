#!/usr/bin/env bash
# 로컬 kind 3노드에 부품 · 테스트 시크릿 · Postgres · 앱 차트를 올림(사용: bash infra/k8s/kind/up.sh)
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../../.." && pwd)"
set -a; . "$root/infra/k8s/versions.env"; set +a
cluster=ggeolmuse

for t in kind kubectl helm docker openssl; do
  command -v "$t" >/dev/null || { echo "$t 없음" >&2; exit 1; }
done
have="$(kind version | awk '{print $2}')"
[ "$have" = "$KIND_VERSION" ] || echo "kind $have(고정은 $KIND_VERSION, 노드 이미지가 안 맞으면 클러스터가 안 뜰 수 있음)" >&2

if ! kind get clusters | grep -qx "$cluster"; then
  kind create cluster --name "$cluster" --image "$KIND_NODE_IMAGE" --config "$here/cluster.yaml"
fi
kubectl config use-context "kind-$cluster"

# 이미지 하나 받기(실패하면 20초씩 더 쉬고 다시, 최대 5번)
pull_image() {
  local n
  for n in 1 2 3 4 5; do
    docker pull -q --platform "$platform" "$1" >/dev/null && return 0
    [ "$n" = 5 ] && return 1
    echo "이미지 받기 실패 ${n}번째: $1, $((n * 20))초 뒤 다시" >&2
    sleep "$((n * 20))"
  done
}

v="$root/infra/k8s/charts/ggeolmuse"
# KIND_PRELOAD=1 이면 차트 이미지를 호스트 docker(로그인한 계정)로 받아 노드에 넣음(노드가 익명으로 받는 횟수 제한 회피, CI)
# digest 로 고정한 이미지는 넣으면 containerd 이름이 어긋나 컨테이너가 안 떠서 노드가 pull secret 으로 직접 받음
if [ "${KIND_PRELOAD:-}" = 1 ]; then
  mapfile -t images < <(helm template ggeolmuse "$v" -f "$v/values-prod.yaml" -f "$v/values-kind.yaml" \
    | sed -nE 's/^[[:space:]]+(- )?image:[[:space:]]*"?([^"[:space:]]+)"?.*/\2/p' | grep -v '@' | sort -u)
  platform="linux/$(docker version -f '{{.Server.Arch}}')"
  for image in "${images[@]}"; do
    pull_image "$image"
  done
  # 한 플랫폼만 묶음(여러 플랫폼 목록을 그대로 넘기면 containerd 저장소의 docker 에서 빠진 층으로 실패)
  archive="$(mktemp)"
  docker save --platform "$platform" -o "$archive" "${images[@]}"
  kind load image-archive --name "$cluster" "$archive"
  rm -f "$archive"
fi

bash "$root/infra/k8s/bootstrap/addons.sh" kind

# DOCKERHUB_USERNAME · DOCKERHUB_TOKEN 이 있으면 노드가 로그인해 받는 pull secret(운영 값의 이름 dockerhub, CI)
if [ -n "${DOCKERHUB_USERNAME:-}" ] && [ -n "${DOCKERHUB_TOKEN:-}" ] && ! kubectl get secret dockerhub >/dev/null 2>&1; then
  auth_file="$(mktemp)"
  chmod 600 "$auth_file"
  printf '{"auths":{"https://index.docker.io/v1/":{"auth":"%s"}}}' \
    "$(printf '%s:%s' "$DOCKERHUB_USERNAME" "$DOCKERHUB_TOKEN" | base64 | tr -d '\n')" > "$auth_file"
  kubectl create secret generic dockerhub --type=kubernetes.io/dockerconfigjson \
    --from-file=.dockerconfigjson="$auth_file" >/dev/null
  rm -f "$auth_file"
  echo "dockerhub pull secret 만듦"
fi

# 테스트용 값(화면 · 로그에 찍지 않음)
if ! kubectl get secret ggeolmuse-secrets >/dev/null 2>&1; then
  env_file="$(mktemp)"
  trap 'rm -f "$env_file"' EXIT
  chmod 600 "$env_file"
  rnd() { openssl rand -hex 16; }
  client="$(rnd)"
  db_password="$(rnd)"
  db="jdbc:postgresql://postgres:5432"
  # 운영은 서비스마다 DB 계정이 따로, kind 는 Postgres 계정 하나를 모든 키에
  db_accounts="$(for s in USER TRADE MARKET BACKTEST CHAT KEYCLOAK BACKUP; do
    printf 'DB_USERNAME_%s=ggeolmuse\nDB_PASSWORD_%s=%s\n' "$s" "$s" "$db_password"; done)"
  cat > "$env_file" <<VALUES
CONFIG_SERVER_USERNAME=config
CONFIG_SERVER_PASSWORD=$(rnd)
DB_USERNAME=ggeolmuse
DB_PASSWORD=$db_password
$db_accounts
KAFKA_UI_PASSWORD=$(rnd)
DB_URL_USER=$db/userdb
DB_URL_TRADE=$db/tradedb
DB_URL_MARKET=$db/marketdb
DB_URL_BACKTEST=$db/backtestdb
DB_URL_CHAT=$db/chatdb
KEYCLOAK_SECRET=$client
KEYCLOAK_CLIENT_SECRET=$client
KEYCLOAK_SERVICE_CLIENT_SECRET_TRADE=$(rnd)
KEYCLOAK_SERVICE_CLIENT_SECRET_USER=$(rnd)
KEYCLOAK_SERVICE_CLIENT_SECRET_BACKTEST=$(rnd)
KEYCLOAK_SERVICE_CLIENT_SECRET_CHAT=$(rnd)
KEYCLOAK_SERVICE_CLIENT_SECRET_MARKET=$(rnd)
KEYCLOAK_ADMIN_CLIENT_SECRET=$(rnd)
KEYCLOAK_ADMIN_USERNAME=admin
KEYCLOAK_ADMIN_PASSWORD=$(rnd)
KEYCLOAK_ADMIN_USER_PASSWORD=$(rnd)
REDIS_PASSWORD=$(rnd)
KAFKA_PASSWORD_ADMIN=$(rnd)
KAFKA_PASSWORD_MONITOR=$(rnd)
KAFKA_PASSWORD_USER=$(rnd)
KAFKA_PASSWORD_TRADE=$(rnd)
KAFKA_PASSWORD_MARKET=$(rnd)
KAFKA_PASSWORD_BACKTEST=$(rnd)
MAIL_USERNAME=kind@example.com
MAIL_PASSWORD=unused
MAIL_FROM=kind@example.com
KOREAEXIM_API_KEY=unused
ALPHAVANTAGE_API_KEY=unused
SEC_USER_AGENT=ggeolmuse-kind kind@example.com
OPENAI_API_KEY=unused
SLACK_WEBHOOK_URL=
VALUES
  kubectl create secret generic ggeolmuse-secrets --from-env-file="$env_file" >/dev/null
  echo "ggeolmuse-secrets 만듦(키 $(grep -c = "$env_file")개)"
fi

kubectl apply -f "$here/postgres.yaml"
kubectl rollout status deployment/postgres --timeout=5m

helm upgrade --install ggeolmuse "$v" \
  -f "$v/values-prod.yaml" -f "$v/values-kind.yaml" \
  --wait --timeout 30m

echo "http://ggeolmuse.localhost:18080 (확인: bash infra/k8s/kind/check.sh)"
