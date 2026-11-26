#!/usr/bin/env bash
set -euo pipefail

PROJECT_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENV_FILE="$PROJECT_ROOT/.env"

SECRET_PATH="secret/banca-project/bank-ms-yanki"

VAULT_EXE="${VAULT_EXE:-}"

if [[ ! -f "$ENV_FILE" ]]; then
  printf 'No existe %s. Crea el archivo local con las variables requeridas.\n' "$ENV_FILE" >&2
  exit 1
fi

if [[ -z "$VAULT_EXE" ]]; then
  if command -v vault >/dev/null 2>&1; then
    VAULT_EXE="$(command -v vault)"
  else
    VAULT_EXE="/c/Dev/Software/vault/vault.exe"
  fi
fi

if [[ ! -f "$VAULT_EXE" && ! -x "$VAULT_EXE" ]]; then
  printf 'No se encontró el ejecutable de Vault: %s\n' "$VAULT_EXE" >&2
  printf 'Define VAULT_EXE o agrega vault al PATH.\n' >&2
  exit 1
fi

set -a
source "$ENV_FILE"
set +a

: "${YANKI_DB_USERNAME:?Define YANKI_DB_USERNAME en .env}"
: "${YANKI_DB_PASSWORD:?Define YANKI_DB_PASSWORD en .env}"
: "${VAULT_TOKEN:?Define VAULT_TOKEN en .env}"

export VAULT_ADDR="${VAULT_ADDR:-http://127.0.0.1:8200}"

"$VAULT_EXE" status >/dev/null

"$VAULT_EXE" kv put "$SECRET_PATH" \
  "YANKI_DB_USERNAME=$YANKI_DB_USERNAME" \
  "YANKI_DB_PASSWORD=$YANKI_DB_PASSWORD" >/dev/null

"$VAULT_EXE" kv get -format=json "$SECRET_PATH" >/dev/null

printf 'Secreto de bank-ms-yanki creado y verificado en %s.\n' "$SECRET_PATH"