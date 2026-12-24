#!/bin/sh
# Writes ops/share/.env with random passwords and keys for the shared demo. Never overwrites it: the
# database already holds these passwords, and data encrypted with a lost key can't be read.
set -eu
cd "$(dirname "$0")"
if [ -e .env ]; then
    echo "ops/share/.env already exists; nothing changed."
    exit 0
fi
password() { openssl rand -hex 8; }
umask 077
cat > .env <<EOF
# Private: git ignores this file.
# Paste your ngrok authtoken right after the = (https://dashboard.ngrok.com/get-started/your-authtoken)
NGROK_AUTHTOKEN=

# Give visitors the reception login only.
SHARE_RECEPTION_PASSWORD=$(password)
SHARE_ADMIN_PASSWORD=$(password)
SHARE_DOCTOR_PASSWORD=$(password)
SHARE_PLATFORM_PASSWORD=$(password)$(password)
SHARE_DISPLAY_KEY=$(password)

SHARE_DATA_KEY=$(openssl rand -base64 32)
SHARE_PHONE_PEPPER=$(openssl rand -base64 32)
BAARI_DB_PASSWORD=$(password)$(password)

BAARI_PROFILES=prod,dev
BAARI_SITE_ADDRESS=:80
COMPOSE_PROFILES=demo,tunnel
# The simulated staff uses the doctor's login, so a visitor who changes reception's password does not
# stop the demo.
BAARI_DRIVE_USER=dr-sharma
BAARI_DRIVE_SPEED=3
EOF
echo "BAARI_DRIVE_PASSWORD=$(sed -n 's/^SHARE_DOCTOR_PASSWORD=//p' .env)" >> .env
echo "Wrote ops/share/.env"
