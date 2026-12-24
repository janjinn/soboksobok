#!/usr/bin/env bash
set -euo pipefail
umask 077

# Never use the app datasource, its credentials, or the user's existing MySQL instance.
project_dir="$(cd "$(dirname "$0")/.." && pwd)"
mysql_dir="${MYSQL_BIN_DIR:-}"
if [[ -z "$mysql_dir" ]]; then
  if command -v mysqld >/dev/null 2>&1; then
    mysql_dir="$(dirname "$(command -v mysqld)")"
  elif [[ -x /opt/homebrew/opt/mysql@8.3/bin/mysqld ]]; then
    mysql_dir=/opt/homebrew/opt/mysql@8.3/bin
  elif [[ -x /opt/homebrew/opt/mysql/bin/mysqld ]]; then
    mysql_dir=/opt/homebrew/opt/mysql/bin
  else
    echo 'MySQL 8+ server tools are required. Set MYSQL_BIN_DIR to their bin directory.' >&2
    exit 1
  fi
fi
for binary in mysqld mysql mysqladmin; do
  [[ -x "$mysql_dir/$binary" ]] || { echo "Missing MySQL executable: $binary" >&2; exit 1; }
done
command -v python3 >/dev/null
work_dir="$(mktemp -d "${TMPDIR:-/tmp}/sobok-mysql-it.XXXXXX")"
# MySQL Unix socket paths are short on macOS; keep the socket directly under /tmp.
socket_path="/tmp/sobok-it-$(basename "$work_dir").sock"
port="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1]); s.close()')"
server_pid=''
cleanup() {
  if [[ -n "$server_pid" ]]; then
    "$mysql_dir/mysqladmin" --no-defaults --socket="$socket_path" --user=root shutdown >/dev/null 2>&1 || kill "$server_pid" 2>/dev/null || true
    wait "$server_pid" 2>/dev/null || true
  fi
  echo "Isolated MySQL stopped. Test artifacts: $work_dir"
}
trap cleanup EXIT
"$mysql_dir/mysqld" --no-defaults --initialize-insecure --datadir="$work_dir/data" --log-error="$work_dir/initialize.log"
"$mysql_dir/mysqld" --no-defaults --datadir="$work_dir/data" --socket="$socket_path" \
  --pid-file="$work_dir/mysql.pid" --port="$port" --bind-address=127.0.0.1 \
  --mysqlx=OFF --performance-schema=ON --skip-log-bin --log-error="$work_dir/mysql.log" &
server_pid=$!
ready=false
for ((attempt=0; attempt<120; attempt++)); do
  if "$mysql_dir/mysqladmin" --no-defaults --socket="$socket_path" --user=root ping >/dev/null 2>&1; then ready=true; break; fi
  if ! kill -0 "$server_pid" 2>/dev/null; then cat "$work_dir/mysql.log" >&2; exit 1; fi
  sleep .25
done
[[ "$ready" == true ]] || { cat "$work_dir/mysql.log" >&2; exit 1; }
python3 - "$project_dir/../database/schema.sql" "$work_dir/schema.sql" <<'PY'
import sys
from pathlib import Path
source = Path(sys.argv[1]).read_text()
assert 'CREATE DATABASE IF NOT EXISTS soboksobok' in source
assert 'USE soboksobok;' in source
source = source.replace('CREATE DATABASE IF NOT EXISTS soboksobok', 'CREATE DATABASE IF NOT EXISTS soboksobok_test_it', 1)
source = source.replace('USE soboksobok;', 'USE soboksobok_test_it;', 1)
Path(sys.argv[2]).write_text(source)
PY
"$mysql_dir/mysql" --no-defaults --socket="$socket_path" --user=root < "$work_dir/schema.sql"
export SOBOK_TEST_JDBC_URL="jdbc:mysql://127.0.0.1:$port/soboksobok_test_it?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Seoul"
echo 'Running against a new local MySQL instance and soboksobok_test_it. No AI components are loaded.'
cd "$project_dir"
if (( $# > 0 )); then
  "$@"
else
  ./mvnw "-Dtest=${SOBOK_IT_TESTS:-TransactionAggregationIntegrationTests}" -Dsobok.mysql.it=true test
fi
