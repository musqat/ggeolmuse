# 빈 DB 를 띄워 표 하나를 덤프하고 목차 읽기
set -eu
export PGDATA=/tmp/pg PGHOST=/tmp
initdb -A trust > /dev/null
pg_ctl -w -o "-k /tmp -c listen_addresses=" -l /tmp/pg.log start > /dev/null
psql -q -c 'create table t (i int)' postgres
pg_dump -Fc -f /tmp/t.dump postgres
[ "$(pg_restore -l /tmp/t.dump | grep -c ' TABLE public t ')" -eq 1 ] || { echo "덤프에 표 없음"; exit 1; }
pg_ctl -m fast stop > /dev/null
echo "ok $(pg_dump --version)"
