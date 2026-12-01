#!/usr/bin/env bash
# 홈서버에서 한 번 실행해 .env.homeserver 를 만든다.
# 이미 있으면 그대로 둔다. 값은 화면에 출력하지 않는다.
#
# DB 접속 정보는 공용 MySQL 의 접속 정보 파일(../_infra/secrets/db-suwonai_database.env)을
# 읽어 앱이 쓰는 이름으로 옮겨 적는다. 그 파일이 없으면 먼저 아래를 실행한다.
#   ~/Servers/_infra/bin/provision-db.sh suwonai_database
set -euo pipefail
cd "$(dirname "$(readlink -f "$0")")/.."
f=.env.homeserver
if [ -f "$f" ]; then
  echo "$f 이(가) 이미 있어 그대로 둡니다."
  exit 0
fi
db_env=../_infra/secrets/db-suwonai_database.env
if [ ! -f "$db_env" ]; then
  echo "$db_env 이(가) 없습니다." >&2
  echo "먼저 ~/Servers/_infra/bin/provision-db.sh suwonai_database 를 실행하세요." >&2
  exit 1
fi
set -a; . "$db_env"; set +a
umask 077
{
  echo "# 홈서버 전용 설정. 저장소에 올리지 않는다."
  echo "# 공용 MySQL 접속 정보. application-prod.yml 에 고정된 DB 주소를 덮어쓴다."
  echo "SPRING_DATASOURCE_URL=jdbc:mysql://${DB_HOST}:${DB_PORT}/${DB_NAME}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Seoul&characterEncoding=UTF-8"
  echo "# application-prod.yml 의 \${PROD_SQL_USER}, \${PROD_SQL_PW} 자리에 들어간다."
  echo "PROD_SQL_USER=${DB_USER}"
  echo "PROD_SQL_PW=${DB_PASSWORD}"
} > "$f"
echo "$f 을(를) 만들었습니다. 항목: $(grep -oE '^[A-Z_0-9]+' "$f" | tr '\n' ' ')"
