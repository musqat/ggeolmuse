#!/usr/bin/env bash
# 아침 기동 확인 스크립트 테스트(운영 값으로 렌더한 CronJob 의 스크립트를 가짜 curl 로 돌림)
set -euo pipefail

root="$(cd "$(dirname "$0")/../../.." && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
fail=0

# CronJob 의 sh 스크립트, 웹훅 파일 경로만 임시 폴더로
helm template ggeolmuse "$root/infra/k8s/charts/ggeolmuse" -f "$root/infra/k8s/charts/ggeolmuse/values-prod.yaml" \
  --show-only templates/monitoring/morning-check.yaml \
  | awk '/^                - \|$/{f=1; next} /^              resources:/{f=0} f { sub(/^                  /, ""); print }' \
  | sed "s#/etc/secrets/SLACK_WEBHOOK_URL#$tmp/webhook#" > "$tmp/check.sh"
echo "https://hooks.test/x" > "$tmp/webhook"

# 가짜 curl: Prometheus 는 처음 STUB_PROM_FAILS 번 연결 실패, 앱 수는 STUB_TOTAL(비면 빈 결과), 웹훅 본문은 sent 에
mkdir "$tmp/bin"
cat > "$tmp/bin/curl" <<'STUB'
#!/usr/bin/env bash
url="" w="" data=""
while [ $# -gt 0 ]; do
  case "$1" in
    -o|-H|--max-time) shift 2 ;;
    -w) w="$2"; shift 2 ;;
    --data|--data-urlencode) data="$2"; shift 2 ;;
    http*) url="$1"; shift ;;
    *) shift ;;
  esac
done
case "$url" in
  "$PROM_URL"*)
    n=$(( $(cat "$STUB_DIR/prom_calls" 2>/dev/null || echo 0) + 1 )); echo "$n" > "$STUB_DIR/prom_calls"
    if [ "$n" -le "$STUB_PROM_FAILS" ]; then [ -n "$w" ] && printf 000; exit 28; fi
    case "$url" in
      */-/ready) printf 200 ;;
      *) if [[ "$data" == *count* && -n "$STUB_TOTAL" ]]; then
           printf '{"status":"success","data":{"resultType":"vector","result":[{"metric":{},"value":[1,"%s"]}]}}' "$STUB_TOTAL"
         else
           printf '{"status":"success","data":{"resultType":"vector","result":[]}}'
         fi ;;
    esac ;;
  "$AM_URL"*) printf '[{"labels":{"alertname":"Watchdog"}}]' ;;
  "$SITE_URL") printf 200 ;;
  https://hooks.test/x) printf '%s' "$data" > "$STUB_DIR/sent"; printf 200 ;;
  *) exit 6 ;;
esac
STUB
printf '#!/bin/sh\n' > "$tmp/bin/sleep"
chmod +x "$tmp/bin/curl" "$tmp/bin/sleep"

# 시나리오 하나: 실패 횟수 · 앱 수 → 슬랙에 간 한 줄
run() {
  rm -f "$tmp/prom_calls" "$tmp/sent"
  PATH="$tmp/bin:$PATH" STUB_DIR="$tmp" STUB_PROM_FAILS="$1" STUB_TOTAL="$2" \
    PROM_URL=http://prom.test:9090 AM_URL=http://am.test:9093 SITE_URL=https://site.test/api/market/price/AAPL \
    sh "$tmp/check.sh" > /dev/null || true
  cat "$tmp/sent" 2>/dev/null
}
check() { if grep -qF "$2" <<<"$3"; then echo "ok    $1"; else echo "FAIL  $1: $3"; fail=1; fi; }

check "파드가 뜬 직후 Prometheus 연결이 두 번 실패해도 기다린 뒤 정상" '아침 기동 확인 정상 · 앱 13개 준비' "$(run 2 13)"
check "Prometheus 에 끝내 닿지 못하면 연결 안 됨" 'Prometheus 연결 안 됨' "$(run 999 13)"
check "Prometheus 는 응답했는데 앱 지표가 비면 지표 없음" 'Prometheus 앱 지표 없음' "$(run 0 '')"

exit "$fail"
