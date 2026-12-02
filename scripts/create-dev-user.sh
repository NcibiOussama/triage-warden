#!/usr/bin/env sh
# Creates (or resets) the local test account in the Keycloak of the running
# stack, so you can sign in to the console during development.
#
#   sh scripts/create-dev-user.sh
#
# Email: dev@triage-warden.test
# Password: TRIAGEWARDEN_DEV_USER_PASSWORD from .env (at least 12 characters)
#
# Development only. In production people create their own account on the
# sign-up page. The passwords never appear on a command line: they go to the
# container as environment variables.
set -eu

cd "$(dirname "$0")/.."

if [ ! -f .env ]; then
  echo "No .env file. Copy .env.example to .env first." >&2
  exit 1
fi

# Read only the one value this script needs from .env.
TRIAGEWARDEN_DEV_USER_PASSWORD=$(sed -n 's/^TRIAGEWARDEN_DEV_USER_PASSWORD=//p' .env | tail -n 1)
export TRIAGEWARDEN_DEV_USER_PASSWORD
if [ "${#TRIAGEWARDEN_DEV_USER_PASSWORD}" -lt 12 ]; then
  echo "Set TRIAGEWARDEN_DEV_USER_PASSWORD in .env (at least 12 characters)." >&2
  exit 1
fi

docker compose exec -T -e TRIAGEWARDEN_DEV_USER_PASSWORD keycloak bash -c '
  set -eu
  kc=/opt/keycloak/bin/kcadm.sh
  config=/tmp/kcadm-dev-user.config
  trap "rm -f $config" EXIT
  $kc config credentials --config "$config" --server http://localhost:8080/auth \
    --realm master --user admin --password "$KC_BOOTSTRAP_ADMIN_PASSWORD" >/dev/null
  email=dev@triage-warden.test
  if [ -z "$($kc get users --config "$config" -r triage-warden -q exact=true -q username=$email --fields id --format csv --noquotes)" ]; then
    $kc create users --config "$config" -r triage-warden -s username=$email -s email=$email \
      -s firstName=Dev -s lastName=User -s enabled=true -s emailVerified=true >/dev/null
    echo "Created $email"
  fi
  $kc set-password --config "$config" -r triage-warden --username $email \
    --new-password "$TRIAGEWARDEN_DEV_USER_PASSWORD"
  echo "Password of $email set from TRIAGEWARDEN_DEV_USER_PASSWORD."
'
