# 버전 표시 · 브로커 접속 시도까지 기동
set -eu
version=$(kafka_exporter --version 2>&1)
echo "$version" | grep -q 'kafka_exporter, version [0-9]' || { echo "버전 없음: $version"; exit 1; }
log=$(kafka_exporter --kafka.server=127.0.0.1:1 2>&1 || true)
echo "$log" | grep -q '127.0.0.1:1: connect: connection refused' || { echo "$log"; exit 1; }
echo "ok $(echo "$version" | head -1 | cut -d' ' -f1-3)"
