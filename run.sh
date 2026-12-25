#!/usr/bin/env bash
# 只启动临时目录里的 MySQL，关闭 TCP，不连接用户的已有实例。
set -euo pipefail
cd "$(dirname "$0")"
base=$(mktemp -d /tmp/mbrank.XXXXXXXX)
chmod 700 "$base"
db=(mysql --no-defaults -uroot --socket="$base/db.sock" --protocol=socket -N -B)
admin=(mysqladmin --no-defaults -uroot --socket="$base/db.sock" --protocol=socket)
cleanup() {
  if [[ -n ${pid:-} ]]; then
    "${admin[@]}" shutdown >/dev/null 2>&1 || kill "$pid" 2>/dev/null || true
    wait "$pid" 2>/dev/null || true
  fi
  rm -rf -- "$base"
}
trap cleanup EXIT
server=(mysqld --no-defaults --datadir="$base/data" --socket="$base/db.sock" --pid-file="$base/pid" --skip-networking --mysqlx=0 --skip-log-bin --log-error="$base/server.log")
"${server[@]}" --initialize-insecure || { tail "$base/server.log"; exit 1; }
"${server[@]}" &
pid=$!
for ((i=0;i<100;i++)); do
  if "${admin[@]}" ping >/dev/null 2>&1; then break; fi
  sleep .1
done
"${db[@]}" < rank.sql > "$base/explain"
cat "$base/explain"
grep -qi 'filesort' "$base/explain"
grep -q 'ix_daily_top' "$base/explain"
! tail -n 1 "$base/explain" | grep -qi 'filesort' || exit 1
# 持锁会话 A 通过命名锁报告就绪。会话 B 用 NOWAIT，避免时间差带来的误判。
"${db[@]}" lab --unbuffered -e "START TRANSACTION; SELECT * FROM challenge WHERE day_id='2026-12-01' FOR UPDATE; SELECT GET_LOCK('ready',0); SELECT SLEEP(3); ROLLBACK;" > "$base/holder" &
holder=$!
for ((i=0;i<50;i++)); do
  if [[ $("${db[@]}" -e "SELECT IS_FREE_LOCK('ready')") = 0 ]]; then break; fi
  sleep .03
done
if "${db[@]}" lab -e "START TRANSACTION; SELECT * FROM challenge WHERE day_id='2026-12-01' FOR UPDATE NOWAIT;" 2>"$base/conflict"; then exit 1; fi
grep '3572' "$base/conflict"
wait "$holder"
"${db[@]}" lab -e "START TRANSACTION; SELECT * FROM challenge WHERE day_id='2026-12-01' FOR UPDATE NOWAIT; UPDATE challenge SET map_id=9; ROLLBACK;"
[[ $("${db[@]}" lab -e 'SELECT map_id FROM challenge') = 1 ]]
echo "PASS: lock conflict, lock release and rollback"
