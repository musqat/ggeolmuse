# HTTPS 요청 한 번(인증서 확인 포함)
set -eu
curl -fsS --retry 3 -o /dev/null https://github.com
echo "ok $(curl --version | head -1 | cut -d' ' -f1-2)"
