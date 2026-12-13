#!/usr/bin/env bash
# kind 3노드 확인: 노드 분산 · NetworkPolicy · 게이트웨이 응답 · 워커 하나를 비울 때 응답
set -uo pipefail

base=http://127.0.0.1:18080
host="Host: ggeolmuse.localhost"
apps=(config-server gateway-server user-service trade-service market-data-service backtest-service chat-service frontend-web keycloak)
fail=0

ok()  { echo "OK   $*"; }
bad() { echo "FAIL $*"; fail=1; }
code() { curl -s -o /dev/null -w '%{http_code}' --max-time 5 -H "$host" "$base$1"; }

echo "== 노드 분산(레플리카 2 가 서로 다른 워커)"
for a in "${apps[@]}"; do
  nodes="$(kubectl get pods -l app="$a" --field-selector=status.phase=Running \
    -o jsonpath='{range .items[*]}{.spec.nodeName}{"\n"}{end}' | sort -u | grep -c .)"
  [ "$nodes" -eq 2 ] && ok "$a 노드 $nodes" || bad "$a 노드 $nodes"
done

echo "== NetworkPolicy(기본 거부, 업무 서비스 · Keycloak 은 정한 출처만)"
probe() {
  kubectl run "np-$1" --rm -i --restart=Never --quiet --image=curlimages/curl:8.11.1 --labels="$2" -- \
    curl -s -o /dev/null -w '%{http_code}' --max-time 3 "$3" 2>/dev/null | tr -dc '0-9'
}
user_url=http://user-service:8080/
trade_url=http://trade-service:8082/
keycloak_url=http://keycloak:8080/auth/realms/master
for target in user-service="$user_url" keycloak="$keycloak_url"; do
  name="${target%%=*}"; url="${target#*=}"
  c="$(probe "deny-$name" role=probe "$url")"
  [ "${c:-000}" = 000 ] && ok "레이블 없는 파드 → $name 막힘" || bad "레이블 없는 파드 → $name $c"
done
# user-service 는 호출 쌍(trade · market-data · backtest · chat)만, trade-service 는 게이트웨이만 받음
c="$(probe allow-user-service app=backtest-service,tier=business-service "$user_url")"
[ "${c:-000}" != 000 ] && ok "backtest-service 레이블 파드 → user-service $c" || bad "backtest-service 레이블 파드 → user-service 막힘"
c="$(probe deny-trade-service-pair app=backtest-service,tier=business-service "$trade_url")"
[ "${c:-000}" = 000 ] && ok "backtest-service 레이블 파드 → trade-service 막힘" || bad "backtest-service 레이블 파드 → trade-service $c"
c="$(probe allow-keycloak tier=business-service "$keycloak_url")"
[ "${c:-000}" != 000 ] && ok "업무 서비스 레이블 파드 → keycloak $c" || bad "업무 서비스 레이블 파드 → keycloak 막힘"

echo "== 게이트웨이 응답(Envoy 노드 포트)"
c="$(code /)"; [ "$c" = 200 ] && ok "/ $c" || bad "/ $c"
c="$(code /api/market/price/AAPL)"; [ "$c" != 000 ] && [ "$c" -lt 500 ] && ok "/api/market/price/AAPL $c" || bad "/api/market/price/AAPL $c"

echo "== 워커 하나 비우기(PDB 로 앱이 남는지)"
# Kafka 데이터가 없는 워커(노드 디스크 볼륨이라 Kafka 를 옮기면 그 노드가 돌아올 때까지 안 뜨고, 그 사이 새 파드가 PDB 를 막음)
kafka_node="$(kubectl get pod kafka-0 -o jsonpath='{.spec.nodeName}')"
worker="$(kubectl get nodes -l '!node-role.kubernetes.io/control-plane' -o name | sed 's#^node/##' | grep -vx "$kafka_node" | head -1)"
log="$(mktemp)"
# 연결 실패(000)는 바로 한 번 더 물어 둘 다 실패면 셈(호스트 포트 넘김의 일시 끊김), 응답 코드가 온 실패는 바로 셈
( while :; do
    c="$(code /)"
    [ "$c" = 000 ] && c="$(code /)"
    [ "$c" = 200 ] || echo "$(date +%T) $c"
    sleep 1
  done ) > "$log" &
watcher=$!
kubectl drain "$worker" --ignore-daemonsets --delete-emptydir-data --timeout=10m >/dev/null
for a in "${apps[@]}"; do
  ready="$(kubectl get deploy "$a" -o jsonpath='{.status.readyReplicas}' 2>/dev/null)"
  [ "${ready:-0}" -ge 1 ] && ok "$worker 비운 뒤 $a 준비 ${ready}" || bad "$worker 비운 뒤 $a 준비 ${ready:-0}"
done
kill "$watcher" 2>/dev/null
errors="$(grep -c . "$log")"
[ "$errors" -eq 0 ] && ok "비우는 동안 / 실패 0" || bad "비우는 동안 / 실패 $errors($(tr '\n' ' ' < "$log"))"
rm -f "$log"
kubectl uncordon "$worker" >/dev/null
echo "($worker 다시 받음. 노드 디스크 볼륨을 쓰는 Kafka · Zookeeper 는 그 노드로 돌아와야 뜸)"

exit "$fail"
