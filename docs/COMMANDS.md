# Commands

```bash
# start infrastructure (postgres, redis, kafka, prometheus, grafana)
docker compose -f ops/docker-compose.yml up -d

# run the app with the dev profile (seeds a demo clinic, log notification channel)
./mvnw -pl baari-app spring-boot:run -Dspring-boot.run.profiles=dev

# full build: format check + unit + integration tests (needs Docker running)
./mvnw verify

# fix formatting
./mvnw spotless:apply

# only unit tests (fast)
./mvnw -pl baari-app test -Dgroups=unit

# simulator: generate 60 days of synthetic history for the demo clinic
./mvnw -pl baari-simulator exec:java -Dexec.args="generate --config sim/demo-clinic.json --days 60 --end 2026-11-20 --out build/sim"

# load it into the dev database (demo clinic must exist: run the app once with the dev profile)
psql "postgresql://baari:baari@localhost:5432/baari" -v csv=build/sim/tokens.csv -f sim/import-history.psql

# backtest: Default, Rolling, calibrated Rolling and the ML candidates; writes docs/eta-evaluation.md
./mvnw -pl baari-app compile exec:java -Dexec.args="--tokens build/sim/tokens.csv --out docs/eta-evaluation.md"

# load test (k6 in Docker; app running with the dev profile and --baari.queue.max-open-tokens=2000)
docker run --rm -i --add-host=host.docker.internal:host-gateway -v "$PWD/load:/load" grafana/k6:1.8.3 run /load/join-and-poll.js
psql "postgresql://baari:baari@localhost:5432/baari" -f load/verify-numbering.sql

# production stack locally (2 app instances, Caddy on :80, demo clinic, simulated reception); stop with down -v
docker compose -f ops/docker-compose.prod.yml --env-file ops/demo.env up -d --build --wait
sh ops/check-fanout.sh   # a stream on app1 must get a call made on app2

# separate copy with private passwords, to share through a temporary public link (needs an ngrok token)
sh ops/share/run.sh      # lists: start, link, stop, fresh, local

# demo activity against any running app (password in BAARI_DRIVE_PASSWORD)
java -cp baari-simulator/target/classes com.baari.simulator.SimulatorMain drive --base-url http://localhost --clinic sharma-clinic --queue dr-sharma --user reception --config sim/demo-clinic.json --speed 3
```

Dev URLs: app http://localhost:8080 (actuator on :8086) · Grafana http://localhost:3000 (dashboard "Baari overview") · Prometheus http://localhost:9090.
Dev seed logins are defined in `application-dev.yml` (never used outside the dev profile).
