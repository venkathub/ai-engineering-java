#!/usr/bin/env bash
# WHAT : start the module apps in the background (logs in ./logs). Usage: scripts/start-all.sh [module-prefix ...]
# WHY  : lets you open every playground page / run the Bruno collection without 18 IntelliJ run configs.
# NOTE : each JVM is capped at 256MB heap; 18 modules need roughly 6GB RAM, so pass prefixes to start fewer, e.g.  scripts/start-all.sh 01 04 18
# KEYS : read from ./.env (git-ignored). Needs `docker compose -f infra/docker-compose.yml up -d` for modules 04, 06, 07, 18.
set -euo pipefail
cd "$(dirname "$0")/.."
[ -f .env ] && { set -a; . ./.env; set +a; }
mkdir -p logs
prefixes=("$@")
for dir in [0-9][0-9]-*/; do
  m=${dir%/}
  if [ ${#prefixes[@]} -gt 0 ]; then ok=0; for p in "${prefixes[@]}"; do [[ $m == $p* ]] && ok=1; done; [ $ok = 1 ] || continue; fi
  jar=$m/target/$m-1.0.0-SNAPSHOT.jar
  [ -f "$jar" ] || { echo "missing $jar - run: ./mvnw -DskipTests package"; continue; }
  nohup java -Xmx256m -XX:+UseSerialGC -jar "$jar" > "logs/$m.log" 2>&1 &
  echo "started $m (pid $!)"
done
