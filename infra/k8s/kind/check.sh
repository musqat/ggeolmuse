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
# 응답 코드(연결 실패는 000), 실행 중에 받으면 출력이 빠질 때가 있어 파드가 끝난 뒤 로그로 읽음
probe() {
  local pod="np-$1"
  kubectl delete pod "$pod" --ignore-not-found >/dev/null
  kubectl run "$pod" --restart=Never --image=curlimages/curl:8.24.0 --labels="$2" --command -- \
    sh -c "curl -s -o /dev/null -w '%{http_code}' --max-time 3 '$3' || true" >/dev/null
  kubectl wait "pod/$pod" --for=jsonpath='{.status.phase}'=Succeeded --timeout=60s >/dev/null
  kubectl logs "$pod"
  kubectl delete pod "$pod" >/dev/null
}
blocked() { [ "$1" = 000 ] && ok "$2 막힘" || bad "$2 ${1:-결과 없음}"; }
reached() {
  case "$1" in
    '') bad "$2 결과 없음" ;;
    000) bad "$2 막힘" ;;
    *) ok "$2 $1" ;;
  esac
}
user_url=http://user-service:8080/
trade_url=http://trade-service:8081/
keycloak_url=http://keycloak:8080/auth/realms/master
blocked "$(probe deny-user-service role=probe "$user_url")" "레이블 없는 파드 → user-service"
blocked "$(probe deny-keycloak role=probe "$keycloak_url")" "레이블 없는 파드 → keycloak"
# 막힘 확인마다 같은 주소를 허용 레이블로도 요청(주소 · 포트가 틀려 막힘으로 보이지 않게)
# user-service 는 호출 쌍(trade · market-data · backtest · chat)만, trade-service 는 게이트웨이만 받음
reached "$(probe allow-user-service app=backtest-service,tier=business-service "$user_url")" "backtest-service 레이블 파드 → user-service"
blocked "$(probe deny-trade-service-pair app=backtest-service,tier=business-service "$trade_url")" "backtest-service 레이블 파드 → trade-service"
reached "$(probe allow-trade-service app=gateway-server,tier=gateway "$trade_url")" "게이트웨이 레이블 파드 → trade-service"
reached "$(probe allow-keycloak tier=business-service "$keycloak_url")" "업무 서비스 레이블 파드 → keycloak"

echo "== Kafka 인증 · ACL(계정 없이는 못 붙고, 계정마다 정한 토픽만)"
# 브로커와 같은 이미지 · 같은 노드의 파드 하나에서 네 가지를 차례로(토픽 작업 레이블로 NetworkPolicy 통과)
kubectl delete pod kafka-acl-check --ignore-not-found >/dev/null
kubectl apply -f - >/dev/null <<POD
apiVersion: v1
kind: Pod
metadata:
  name: kafka-acl-check
  labels: {app: kafka-topics-init}
spec:
  restartPolicy: Never
  nodeName: $(kubectl get pod kafka-0 -o jsonpath='{.spec.nodeName}')
  containers:
    - name: check
      image: $(kubectl get statefulset kafka -o jsonpath='{.spec.template.spec.containers[0].image}')
      env: [{name: KAFKA_HEAP_OPTS, value: "-Xmx128m"}]
      volumeMounts: [{name: passwords, mountPath: /etc/secrets, readOnly: true}]
      command:
        - bash
        - -c
        - |
          umask 077
          conf() {
            printf 'security.protocol=SASL_PLAINTEXT\nsasl.mechanism=SCRAM-SHA-512\nsasl.jaas.config=org.apache.kafka.common.security.scram.ScramLoginModule required username="%s" password="%s";\n' \
              "\$1" "\$(cat "/etc/secrets/\$2")" > "/tmp/\$1.properties"
          }
          conf admin KAFKA_PASSWORD_ADMIN
          conf backtest-service KAFKA_PASSWORD_BACKTEST
          conf monitor KAFKA_PASSWORD_MONITOR
          bs="--bootstrap-server kafka:9092"
          denied() { grep -q 'TopicAuthorizationException\|Not authorized to access topics' && echo "\$1 denied" || echo "\$1 allowed"; }
          timeout 60 /opt/kafka/bin/kafka-topics.sh \$bs --command-config /tmp/admin.properties --list >/dev/null 2>&1 && echo "admin ok" || echo "admin failed"
          timeout 30 /opt/kafka/bin/kafka-topics.sh \$bs --list >/dev/null 2>&1 && echo "anonymous allowed" || echo "anonymous denied"
          echo check | timeout 60 /opt/kafka/bin/kafka-console-producer.sh \$bs --command-config /tmp/backtest-service.properties \
            --topic trading.trade.completed 2>&1 | denied write
          timeout 60 /opt/kafka/bin/kafka-console-consumer.sh \$bs --command-config /tmp/monitor.properties \
            --topic user.email.send --partition 0 --offset earliest --timeout-ms 10000 2>&1 | denied read
  volumes:
    - name: passwords
      secret: {secretName: ggeolmuse-secrets}
POD
kubectl wait pod/kafka-acl-check --for=jsonpath='{.status.phase}'=Succeeded --timeout=4m >/dev/null 2>&1
acl="$(kubectl logs kafka-acl-check 2>/dev/null)"
kubectl delete pod kafka-acl-check --ignore-not-found >/dev/null
expect() { grep -qx "$1" <<<"$acl" && ok "$2" || bad "$2 — $(grep "^${1%% *} " <<<"$acl" || echo 결과 없음)"; }
expect "admin ok" "admin 계정으로 토픽 목록"
expect "anonymous denied" "계정 없는 접속 막힘"
expect "write denied" "backtest-service 계정 → trading.trade.completed 쓰기 막힘"
expect "read denied" "monitor 계정 → user.email.send 읽기 막힘"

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
echo "($worker 다시 받음. 노드 디스크 볼륨을 쓰는 Kafka 는 그 노드로 돌아와야 뜸)"

exit "$fail"
