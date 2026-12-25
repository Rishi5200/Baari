# Caddy, built again with the current Go. The released 2.11.9 was compiled with Go 1.27.3, whose web
# server can be crashed by a request over the size limit in our Caddyfile (CVE-2026-97054, ADR 0030).
# The official image can come back once a release is built with Go 1.27.5 or later.
FROM caddy:2.11.9-builder AS build
RUN xcaddy build v2.11.9 --output /caddy

FROM caddy:2.11.9
RUN apk upgrade --no-cache
COPY --from=build /caddy /usr/bin/caddy
