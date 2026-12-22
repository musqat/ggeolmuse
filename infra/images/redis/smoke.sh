# 비밀번호를 켜고 쓰기 · 읽기
set -eu
redis-server --requirepass smoke --save "" --dir /tmp > /tmp/redis.log 2>&1 &
export REDISCLI_AUTH=smoke
n=0
until [ "$(redis-cli ping 2> /dev/null)" = PONG ]; do
  n=$((n + 1))
  [ "$n" -lt 20 ] || { cat /tmp/redis.log; exit 1; }
  sleep 1
done
redis-cli set k v > /dev/null
[ "$(redis-cli get k)" = v ] || { echo "쓴 값을 못 읽음"; exit 1; }
echo "ok $(redis-server --version | cut -d' ' -f3)"
