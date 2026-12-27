#!/usr/bin/env bash
# 컨트롤 플레인에서 클러스터를 처음부터 세움: init → 워커 join 대기 → 부품 → 앱 반영 대기(다시 돌리면 끝난 단계는 건너뜀, 사용: sudo rebuild.sh [워커 수])
set -euo pipefail

workers="${1:-2}"
here="$(cd "$(dirname "$0")" && pwd)"
export KUBECONFIG="${ADMIN_CONF:-/etc/kubernetes/admin.conf}"
log="${REBUILD_LOG:-/var/log/ggeolmuse-rebuild.log}"
poll="${POLL_SECONDS:-10}"

# 단계 이름 · 걸린 초를 화면과 기록에(사용: stage <이름> <명령...>)
stage() {
  local name="$1" from=$SECONDS; shift
  echo "== $name"
  "$@"
  echo "$(date '+%F %T') $name $((SECONDS - from))초" | tee -a "$log"
}

# 조건이 맞을 때까지 대기(사용: wait_until <초> <설명> <명령...>)
wait_until() {
  local limit="$1" what="$2" from=$SECONDS; shift 2
  until "$@"; do
    [ $((SECONDS - from)) -lt "$limit" ] || { echo "시간 초과: $what" >&2; return 1; }
    sleep "$poll"
  done
}

init() {
  if [ -f "$KUBECONFIG" ]; then
    # kubeadm 은 API 서버가 뜨기 전에 이 파일을 씀(응답이 없으면 중간에 실패한 init)
    kubectl get --raw=/readyz >/dev/null 2>&1 || {
      echo "init 이 중간에 실패함, sudo kubeadm reset -f 뒤 다시 실행"
      return 1
    }
    echo "이미 init 된 컨트롤 플레인, 워커 join 명령만 다시 냄"
    kubeadm token create --ttl 1h --print-join-command
  else
    bash "$here/control-plane.sh"
  fi
}

nodes_joined() {
  local n
  n="$(kubectl get nodes --no-headers 2>/dev/null | wc -l)"
  echo "노드 $n / $((workers + 1))"
  [ "$n" -gt "$workers" ]
}

# 앱 차트까지 생겼고 Application 이 모두 Synced · Healthy
apps_ready() {
  local apps waiting
  apps="$(kubectl -n argocd get applications --no-headers \
    -o custom-columns='NAME:.metadata.name,SYNC:.status.sync.status,HEALTH:.status.health.status' 2>/dev/null || true)"
  waiting="$(awk '$2 != "Synced" || $3 != "Healthy" { print $1 "(" $2 "/" $3 ")" }' <<<"$apps" | xargs)"
  echo "아직: ${waiting:-없음}"
  grep -q '^ggeolmuse ' <<<"$apps" && [ -z "$waiting" ]
}

stage "컨트롤 플레인" init
stage "워커 join" wait_until 1800 "워커 $workers 대 join" nodes_joined
stage "부품" bash "$here/addons.sh" aws
stage "앱 반영" wait_until 2700 "ArgoCD Application 모두 Synced · Healthy" apps_ready
kubectl get nodes -o wide
echo "걸린 시간: $log"
