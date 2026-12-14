#!/usr/bin/env bash
# Local-only HTTP, PostgreSQL and Mailpit. SePay calls the external API v2 Sandbox over HTTPS.
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ ! -f .env ]]; then
  echo 'Copy .env.example to .env and supply the local credentials first.' >&2
  exit 1
fi
if [[ -x /usr/libexec/java_home ]]; then
  JAVA_HOME=$(/usr/libexec/java_home -v 21)
  export JAVA_HOME
  export PATH="$JAVA_HOME/bin:$PATH"
fi
docker compose --profile dev-mail up -d --wait db mailpit
./mvnw -B -DskipTests package
exec java -jar target/cinema-0.0.1-SNAPSHOT.jar \
  --spring.config.import='file:./.env[.properties]' \
  --spring.profiles.active=dev-mail --server.address=127.0.0.1 --server.port=8080
