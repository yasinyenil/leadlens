#!/usr/bin/env bash
# LeadLens development orchestrator.
#
#   ./scripts/dev.sh start [react|angular]
#                             Postgres + backend + frontend. Ctrl+C stops all of them.
#   ./scripts/dev.sh stop     stops anything left running (containers and ports 8080/5173/4200)
#   ./scripts/dev.sh status   what is up right now
#   ./scripts/dev.sh logs     tail the backend and frontend logs of the last run
#
# Two frontends exist while the React one is on trial (ADR-0015). `start` runs the React one (frontend-react,
# port 5173) unless told otherwise: `start angular`, or LEADLENS_FRONTEND=angular, runs frontend/ on 4200.
#
# The backend runs natively when a JDK 25+ is on the PATH, otherwise in the
# gradle:9.7.1-jdk25 container. Logs are written to .dev/ (git-ignored).
set -uo pipefail
cd "$(dirname "$0")/.."
ROOT="$(pwd)"

COMPOSE=(docker compose -f infra/docker-compose.yml)
BACKEND_CONTAINER=leadlens-dev-backend
GRADLE_IMAGE=gradle:9.7.1-jdk25
LOG_DIR="$ROOT/.dev"
BACKEND_LOG="$LOG_DIR/backend.log"
FRONTEND_LOG="$LOG_DIR/frontend.log"
BACKEND_PORT=8080
ANGULAR_PORT=4200
REACT_PORT=5173

# Which frontend: the second argument, else LEADLENS_FRONTEND, else React.
FRONTEND="${2:-${LEADLENS_FRONTEND:-react}}"
case "$FRONTEND" in
  react)   FRONTEND_DIR=frontend-react; FRONTEND_PORT=$REACT_PORT ;;
  angular) FRONTEND_DIR=frontend;       FRONTEND_PORT=$ANGULAR_PORT ;;
  *) printf '[dev] bilinmeyen frontend "%s" (react veya angular)\n' "$FRONTEND" >&2; exit 1 ;;
esac

info() { printf '\033[1;36m[dev]\033[0m %s\n' "$*"; }
warn() { printf '\033[1;33m[dev]\033[0m %s\n' "$*"; }
fail() { printf '\033[1;31m[dev]\033[0m %s\n' "$*" >&2; exit 1; }

# --- helpers -----------------------------------------------------------------

has_jdk25() {
  command -v java >/dev/null 2>&1 && java -version 2>&1 | grep -qE '"(2[5-9]|[3-9][0-9])\.'
}

port_pids() { # Windows PIDs listening on a port; MSYS pids cannot be passed to taskkill
  netstat -ano 2>/dev/null | grep -E "LISTENING" | grep -E ":$1[[:space:]]" | awk '{print $NF}' | sort -u
}

kill_port() {
  local port="$1" pid
  for pid in $(port_pids "$port"); do
    [ "$pid" = "0" ] && continue
    taskkill //F //T //PID "$pid" >/dev/null 2>&1 && info "port $port serbest bırakıldı (pid $pid)"
  done
}

wait_for() { # wait_for <url> <seconds> <label>
  local url="$1" deadline=$(( SECONDS + $2 )) label="$3"
  while [ "$SECONDS" -lt "$deadline" ]; do
    if curl -s -o /dev/null "$url"; then return 0; fi
    sleep 2
  done
  warn "$label hâlâ yanıt vermiyor ($url) — logları kontrol et: ./scripts/dev.sh logs"
  return 1
}

ensure_env() {
  [ -f .env ] && return 0
  info ".env bulunamadı, .env.example'dan üretiliyor"
  # her secret ayrı: biri sızarsa diğerleri ayakta kalır
  local db_password grafana_password metrics_token
  db_password="$(random_secret 24)"
  grafana_password="$(random_secret 24)"
  metrics_token="$(random_secret 40)"
  sed -e "s/^POSTGRES_PASSWORD=.*/POSTGRES_PASSWORD=$db_password/" \
      -e "s/^GRAFANA_ADMIN_PASSWORD=.*/GRAFANA_ADMIN_PASSWORD=$grafana_password/" \
      -e "s/^LEADLENS_METRICS_TOKEN=.*/LEADLENS_METRICS_TOKEN=$metrics_token/" .env.example > .env
  chmod 600 .env 2>/dev/null || true
}

random_secret() {
  head -c 64 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c "$1"
}

# --- lifecycle ---------------------------------------------------------------

cleanup() {
  trap - INT TERM EXIT
  echo
  info "kapatılıyor..."
  docker rm -f "$BACKEND_CONTAINER" >/dev/null 2>&1 || true
  kill_port "$FRONTEND_PORT"
  kill_port "$BACKEND_PORT"
  kill $(jobs -p) 2>/dev/null || true
  "${COMPOSE[@]}" stop >/dev/null 2>&1 || true
  info "her şey durduruldu. Veriler (pgdata volume) korunuyor."
}

# Bazı kurumsal/antivirüs TLS denetimleri (ör. Avast Web Shield) her HTTPS bağlantısını kendi kök sertifikasıyla
# yeniden imzalar. JDK bu kökü tanımadığı için Overpass, Jobsuche gibi tüm dış çağrılar
# "PKIX path building failed" ile düşer. Çözüm: JDK'nin cacerts kopyasına o kökü ekleyip .dev/truststore.jks olarak
# kaydetmek (git'e girmez). Oluşturmak için:
#   keytool -importkeystore -srckeystore "$JAVA_HOME/lib/security/cacerts" -srcstorepass changeit #           -destkeystore .dev/truststore.jks -deststorepass changeit
#   openssl s_client -showcerts -connect example.com:443 </dev/null 2>/dev/null | openssl x509 > .dev/mitm-root.pem
#   keytool -importcert -noprompt -alias mitm -file .dev/mitm-root.pem #           -keystore .dev/truststore.jks -storepass changeit
# Dosya yoksa hiçbir şey eklenmez ve JDK kendi güven deposunu kullanır.
java_tls_opts() {
  [ -f "$LOG_DIR/truststore.jks" ] || return 0
  local path
  path="$(cygpath -w "$LOG_DIR/truststore.jks" 2>/dev/null || echo "$LOG_DIR/truststore.jks")"
  printf -- '-Djavax.net.ssl.trustStore=%s -Djavax.net.ssl.trustStorePassword=changeit' "$path"
}

start() {
  docker info >/dev/null 2>&1 || fail "Docker Desktop çalışmıyor. Önce onu başlat."
  command -v node >/dev/null 2>&1 || fail "Node.js bulunamadı (24 LTS gerekli)."
  ensure_env
  mkdir -p "$LOG_DIR"
  : > "$BACKEND_LOG"; : > "$FRONTEND_LOG"

  # Eski kalıntıları temizle, portlar boş başlasın
  docker rm -f "$BACKEND_CONTAINER" >/dev/null 2>&1 || true
  kill_port "$BACKEND_PORT"; kill_port "$FRONTEND_PORT"

  trap cleanup INT TERM EXIT

  info "Postgres başlatılıyor..."
  if ! "${COMPOSE[@]}" up -d --wait >/dev/null 2>&1; then
    "${COMPOSE[@]}" up -d --wait # hatayı göster
    fail "Postgres başlatılamadı."
  fi

  if curl -s -o /dev/null -m 2 http://localhost:11434/api/tags; then
    info "Ollama çalışıyor"
  else
    warn "Ollama yanıt vermiyor — LLM özellikleri çalışmaz (uygulama yine de açılır)"
  fi

  if has_jdk25; then
    info "backend başlatılıyor (yerel JDK)"
    [ -n "$(java_tls_opts)" ] && info "TLS güven deposu kullanılıyor: .dev/truststore.jks"
    ( cd backend && JAVA_TOOL_OPTIONS="$(java_tls_opts)" ./gradlew bootRun 2>&1 | tee "$BACKEND_LOG" | sed 's/^/[backend] /' ) &
  else
    warn "JDK 25 bulunamadı, backend konteynerde çalıştırılıyor ($GRADLE_IMAGE)"
    ( MSYS_NO_PATHCONV=1 docker run --rm --name "$BACKEND_CONTAINER" \
        --network leadlens_default -p "127.0.0.1:$BACKEND_PORT:8080" -p 127.0.0.1:8000:8000 \
        -v "$ROOT:/work" -w /work/backend \
        -v leadlens-gradle-home:/home/gradle/.gradle -e GRADLE_USER_HOME=/home/gradle/.gradle \
        -e SPRING_DATASOURCE_URL=jdbc:postgresql://postgres:5432/leadlens \
        -e LEADLENS_OLLAMA_BASE_URL=http://host.docker.internal:11434 \
        --add-host host.docker.internal:host-gateway \
        "$GRADLE_IMAGE" ./gradlew bootRun --no-configuration-cache 2>&1 \
      | tee "$BACKEND_LOG" | sed 's/^/[backend] /' ) &
  fi

  [ -d "$FRONTEND_DIR/node_modules" ] || ( info "npm ci çalıştırılıyor (ilk kurulum)"; cd "$FRONTEND_DIR" && npm ci --no-audit --no-fund >/dev/null )
  info "frontend başlatılıyor ($FRONTEND, $FRONTEND_DIR)"
  ( cd "$FRONTEND_DIR" && npm start 2>&1 | tee "$FRONTEND_LOG" | sed 's/^/[frontend] /' ) &

  wait_for "http://localhost:$BACKEND_PORT/actuator/health" 300 "backend"
  wait_for "http://localhost:$FRONTEND_PORT" 180 "frontend"

  local password
  password="$(grep -o "Using a generated password for user '[^']*': [^ ]*" "$BACKEND_LOG" | tail -1 | awk '{print $NF}')"

  printf '\n  \033[1;32mLeadLens hazır\033[0m\n'
  printf '    Uygulama       http://localhost:%s  (%s)\n' "$FRONTEND_PORT" "$FRONTEND"
  printf '    API / Swagger  http://localhost:%s/swagger-ui.html\n' "$BACKEND_PORT"
  printf '    JobRunr        http://localhost:8000\n'
  printf '    Health         http://localhost:%s/actuator/health\n' "$BACKEND_PORT"
  if [ -n "$password" ]; then
    printf '    Giriş          admin / %s\n' "$password"
    printf '                   (sabit parola için .env içindeki LEADLENS_ADMIN_PASSWORD_HASH doldur)\n'
  else
    printf '    Giriş          admin / .env içindeki parolan\n'
  fi
  printf '\n  Durdurmak için Ctrl+C\n\n'

  wait
}

stop() {
  info "durduruluyor..."
  docker rm -f "$BACKEND_CONTAINER" >/dev/null 2>&1 || true
  kill_port "$REACT_PORT"; kill_port "$ANGULAR_PORT"   # whichever frontend was left running
  kill_port "$BACKEND_PORT"
  "${COMPOSE[@]}" stop >/dev/null 2>&1 || true
  info "tamam"
}

http_status() { # "HTTP 200" or "kapalı"
  local code
  code="$(curl -s -o /dev/null -w '%{http_code}' -m 3 "$1" 2>/dev/null)"
  if [ -z "$code" ] || [ "$code" = "000" ]; then echo "kapalı"; else echo "HTTP $code"; fi
}

status() {
  local services
  services="$("${COMPOSE[@]}" ps --status running --services 2>/dev/null | tr '\n' ' ' | sed 's/[[:space:]]*$//')"
  printf 'Postgres   : %s\n' "${services:-kapalı}"
  printf 'Backend    : %s\n' "$(http_status "http://localhost:$BACKEND_PORT/actuator/health")"
  printf 'React      : %s\n' "$(http_status "http://localhost:$REACT_PORT")"
  printf 'Angular    : %s\n' "$(http_status "http://localhost:$ANGULAR_PORT")"
  printf 'Ollama     : %s\n' "$(http_status http://localhost:11434/api/tags)"
}

case "${1:-start}" in
  start) start ;;
  stop) stop ;;
  status) status ;;
  logs) tail -n 50 -f "$BACKEND_LOG" "$FRONTEND_LOG" ;;
  *) fail "kullanım: $0 [start [react|angular]|stop|status|logs]" ;;
esac
