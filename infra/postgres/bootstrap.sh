#!/usr/bin/env bash
# Creates the service databases and users. Safe to run on every start: it also applies changed passwords.
# A job, not an initdb script, because initdb scripts are skipped when the data volume already exists.
set -euo pipefail

for name in B2B_LENDING_OWNER_PASSWORD B2B_LENDING_APP_PASSWORD B2B_PAYMENT_OWNER_PASSWORD B2B_PAYMENT_APP_PASSWORD \
    B2B_KNOWLEDGE_PASSWORD KEYCLOAK_DB_PASSWORD; do
    value="${!name:-}"
    if ((${#value} < 16)); then
        echo "bootstrap: $name must have at least 16 characters" >&2
        exit 1
    fi
done

psql -X -q -v ON_ERROR_STOP=1 -f /bootstrap/bootstrap.sql
echo "bootstrap: databases and users are ready"
