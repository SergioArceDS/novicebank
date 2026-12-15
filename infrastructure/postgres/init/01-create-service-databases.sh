#!/bin/bash
set -euo pipefail

create_service_database() {
    local service="$1"
    local password="$2"
    local role="${service}_service"
    local database="${service}_db"

    psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
        -v role="$role" -v database="$database" -v password="$password" <<-'SQL'
		CREATE ROLE :"role" LOGIN PASSWORD :'password';
		CREATE DATABASE :"database" OWNER :"role";
		REVOKE ALL ON DATABASE :"database" FROM PUBLIC;
	SQL

    psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$database" \
        -v role="$role" <<-'SQL'
		REVOKE ALL ON SCHEMA public FROM PUBLIC;
		ALTER SCHEMA public OWNER TO :"role";
	SQL

    echo "Created database ${database} owned by ${role}"
}

create_service_database account "$ACCOUNT_DB_PASSWORD"
create_service_database transfer "$TRANSFER_DB_PASSWORD"
create_service_database notification "$NOTIFICATION_DB_PASSWORD"
