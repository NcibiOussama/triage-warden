#!/usr/bin/env sh
# Makes a user a platform admin in the Keycloak of the running stack:
#
#   sh scripts/make-platform-admin.sh someone@example.com
#
# A platform admin sees the Platform page: organisations, usage counts, and
# can suspend an organisation. It gives no access to any organisation's
# reports, code or keys. The user must sign out and in again.
#
# Also adds the role and the token mapper to a realm imported before they
# existed (a realm import never changes an existing realm).
set -eu

cd "$(dirname "$0")/.."

if [ "$#" -ne 1 ]; then
  echo "Usage: sh scripts/make-platform-admin.sh <email>" >&2
  exit 1
fi

docker compose exec -T -e TW_ADMIN_EMAIL="$1" keycloak bash -c '
  set -eu
  kc=/opt/keycloak/bin/kcadm.sh
  config=/tmp/kcadm-platform-admin.config
  realm=triage-warden
  trap "rm -f $config" EXIT
  $kc config credentials --config "$config" --server http://localhost:8080/auth \
    --realm master --user admin --password "$KC_BOOTSTRAP_ADMIN_PASSWORD" >/dev/null

  if ! $kc get roles/platform-admin --config "$config" -r $realm >/dev/null 2>&1; then
    $kc create roles --config "$config" -r $realm -s name=platform-admin \
      -s "description=Runs the platform. Gives no access to any organisation data." >/dev/null
    echo "Created the role platform-admin"
  fi

  client=$($kc get clients --config "$config" -r $realm -q clientId=triage-warden-console --fields id --format csv --noquotes)
  if ! $kc get clients/$client/protocol-mappers/models --config "$config" -r $realm --fields name --format csv --noquotes | grep -qx "realm roles"; then
    $kc create clients/$client/protocol-mappers/models --config "$config" -r $realm -f - >/dev/null <<JSON
{"name":"realm roles","protocol":"openid-connect","protocolMapper":"oidc-usermodel-realm-role-mapper",
 "config":{"multivalued":"true","claim.name":"roles","jsonType.label":"String","id.token.claim":"true",
           "access.token.claim":"true","userinfo.token.claim":"true","introspection.token.claim":"true"}}
JSON
    echo "Added the roles to the login token"
  fi

  $kc add-roles --config "$config" -r $realm --uusername "$TW_ADMIN_EMAIL" --rolename platform-admin
  echo "$TW_ADMIN_EMAIL is a platform admin. Sign out and in again to use it."
'
