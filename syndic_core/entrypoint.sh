#!/usr/bin/env bash
set -e

echo "Waiting for PostgreSQL at ${PGHOST:-db}:${PGPORT:-5432}..."
until pg_isready -h "${PGHOST:-db}" -p "${PGPORT:-5432}" -U "${PGUSER:-postgres}" >/dev/null 2>&1; do
  sleep 1
done

echo "Installing dependencies if needed..."
mix deps.get

echo "Running Ecto create and migrations..."
mix ecto.create
mix ecto.migrate

echo "Starting Phoenix server..."
exec mix phx.server
