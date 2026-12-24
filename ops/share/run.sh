#!/bin/sh
# The shared demo (see compose.yml):
#
#   sh ops/share/run.sh start    start it, open the public link and print it
#   sh ops/share/run.sh link     print the link and the login for visitors again
#   sh ops/share/run.sh stop     close the link and stop everything; the data stays
#   sh ops/share/run.sh fresh    delete this copy's data and start again (a visitor closed the day,
#                                changed the password, or left something behind)
#   sh ops/share/run.sh local    start it without the public link, on http://localhost:8090
#
# Anything else goes to docker compose, for example: sh ops/share/run.sh logs app1
set -eu
cd "$(dirname "$0")/../.."
export MSYS_NO_PATHCONV=1 # Git Bash on Windows would rewrite container paths such as /tmp
sh ops/share/setup.sh > /dev/null

# Telegram alerts use the bot whose token is in ops/.env. Telegram lets only one running app read a
# bot's messages, so start the normal demo without ops/.env while this copy runs.
BAARI_TELEGRAM_TOKEN=$(sed -n 's/^BAARI_TELEGRAM_TOKEN=//p' ops/.env 2> /dev/null | tr -d '\r' || true)
export BAARI_TELEGRAM_TOKEN

compose() {
    docker compose -f ops/docker-compose.prod.yml -f ops/share/compose.yml --env-file ops/share/.env "$@"
}

setting() { sed -n "s/^$1=//p" ops/share/.env | tr -d '\r'; }

need_token() {
    if [ -z "$(setting NGROK_AUTHTOKEN)" ]; then
        echo "Paste your ngrok authtoken into ops/share/.env first (or use: run.sh local)." >&2
        exit 1
    fi
}

up() {
    compose up -d --wait --wait-timeout 300
    history
}

# 60 simulated days up to yesterday, so estimates and statistics have something to work with.
# clinic.json has consultations a third as long as sim/demo-clinic.json, because the simulated staff
# works at BAARI_DRIVE_SPEED=3: with normal history the estimates would be three times too long.
history() {
    sql='select count(*) from queue_day where service_date < current_date'
    [ "$(compose exec -T postgres psql -U baari -d baari -tAc "$sql" < /dev/null | tr -d '\r')" = 0 ] || return 0
    yesterday=$(compose exec -T postgres date -d yesterday +%F < /dev/null | tr -d '\r')
    # The driver image holds the simulator; it writes the file inside its own container.
    compose exec -T driver sh -c 'cat > /tmp/clinic.json' < ops/share/clinic.json
    compose exec -T driver java -cp simulator.jar com.baari.simulator.SimulatorMain generate \
        --config /tmp/clinic.json --days 60 --end "$yesterday" --out /tmp/sim < /dev/null
    compose exec -T driver cat /tmp/sim/tokens.csv < /dev/null | compose exec -T postgres sh -c 'cat > /tmp/tokens.csv'
    for f in import-history.psql import-history.sql; do
        compose exec -T postgres sh -c "cat > /tmp/$f" < "sim/$f"
    done
    compose exec -T postgres psql -q -U baari -d baari -v csv=/tmp/tokens.csv -f /tmp/import-history.psql < /dev/null
}

link() {
    url=
    for _ in 1 2 3 4 5 6 7 8 9 10; do
        url=$(compose logs --no-log-prefix ngrok 2> /dev/null | sed -n 's/.* url=\(https:[^ ]*\).*/\1/p' | tail -n 1)
        [ -n "$url" ] && break
        sleep 2
    done
    if [ -z "$url" ]; then
        echo "No link yet. ngrok says:" >&2
        compose logs --tail 5 ngrok >&2
        exit 1
    fi
    echo "Patient page:  $url/j/sharma-clinic/dr-sharma"
    echo "Staff login:   $url/login   (user: reception, password: $(setting SHARE_RECEPTION_PASSWORD))"
}

case "${1:-}" in
    start) need_token; up; link ;;
    local) COMPOSE_PROFILES=demo; export COMPOSE_PROFILES; up; echo "Running on http://localhost:8090" ;;
    link) link ;;
    stop) compose stop ;;
    fresh)
        # Only this project's containers and volumes (baari-share); the normal demo is not touched.
        compose down --volumes
        if [ -n "$(setting NGROK_AUTHTOKEN)" ]; then up; link; else sh ops/share/run.sh local; fi
        ;;
    "") sed -n '2,12p' "$0" ;;
    *) compose "$@" ;;
esac
