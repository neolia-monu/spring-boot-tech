#!/bin/bash
set -euo pipefail

PRIMARY_HOST="${POSTGRES_PRIMARY_HOST:-postgres-primary}"
PRIMARY_PORT="${POSTGRES_PRIMARY_PORT:-5432}"
REPL_USER="${POSTGRES_REPLICATION_USER:-replicator}"
REPL_PASS="${POSTGRES_REPLICATION_PASSWORD:-replicator_dev}"

if [ ! -s "$PGDATA/PG_VERSION" ]; then
    echo "Initializing standby replica from ${PRIMARY_HOST}:${PRIMARY_PORT}..."
    rm -rf "${PGDATA:?}"/*
    until pg_isready -h "$PRIMARY_HOST" -p "$PRIMARY_PORT" -U "$POSTGRES_USER"; do
        echo "Waiting for PostgreSQL primary..."
        sleep 2
    done
    PGPASSWORD="$REPL_PASS" pg_basebackup -h "$PRIMARY_HOST" -p "$PRIMARY_PORT" -U "$REPL_USER" \
        -D "$PGDATA" -Fp -Xs -P -R
    chmod 0700 "$PGDATA"
    chown -R postgres:postgres "$PGDATA"
fi

exec gosu postgres postgres -c hot_standby=on
