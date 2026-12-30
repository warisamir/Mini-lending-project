-- Run by bootstrap.sh as the database admin. Every statement can be repeated.

-- Keep passwords out of the server log.
SET log_statement = 'none';
SET log_min_error_statement = 'panic';
SET log_min_duration_statement = -1;

-- Read from the environment, so passwords never appear in process arguments.
\getenv lending_owner_password B2B_LENDING_OWNER_PASSWORD
\getenv lending_app_password B2B_LENDING_APP_PASSWORD
\getenv payment_owner_password B2B_PAYMENT_OWNER_PASSWORD
\getenv payment_app_password B2B_PAYMENT_APP_PASSWORD
\getenv knowledge_password B2B_KNOWLEDGE_PASSWORD
\getenv keycloak_password KEYCLOAK_DB_PASSWORD

SELECT format('CREATE ROLE %I', name)
FROM (VALUES ('b2b_lending_owner'), ('b2b_lending_app'), ('b2b_payment_owner'), ('b2b_payment_app'),
             ('b2b_knowledge'), ('keycloak')) AS wanted(name)
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = name)
\gexec

ALTER ROLE b2b_lending_owner LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD :'lending_owner_password';
ALTER ROLE b2b_lending_app   LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD :'lending_app_password';
ALTER ROLE b2b_payment_owner LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD :'payment_owner_password';
ALTER ROLE b2b_payment_app   LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD :'payment_app_password';
ALTER ROLE b2b_knowledge     LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD :'knowledge_password';
ALTER ROLE keycloak          LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD :'keycloak_password';

SELECT format('CREATE DATABASE %I OWNER %I', name, owner)
FROM (VALUES ('b2b_lending', 'b2b_lending_owner'), ('b2b_payment', 'b2b_payment_owner'),
             ('b2b_knowledge', 'b2b_knowledge'),
             ('keycloak', 'keycloak')) AS wanted(name, owner)
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = name)
\gexec

-- By default every user may connect to every database. Allow only the listed ones.
SELECT format('REVOKE ALL ON DATABASE %I FROM PUBLIC', datname) FROM pg_database WHERE datallowconn
\gexec
GRANT CONNECT ON DATABASE b2b_lending TO b2b_lending_app;
GRANT CONNECT ON DATABASE b2b_payment TO b2b_payment_app;

\connect b2b_lending
ALTER SCHEMA public OWNER TO b2b_lending_owner;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO b2b_lending_app;
-- New tables are append-only for the app. A migration must grant UPDATE or DELETE where a table needs it.
ALTER DEFAULT PRIVILEGES FOR ROLE b2b_lending_owner IN SCHEMA public GRANT SELECT, INSERT ON TABLES TO b2b_lending_app;
ALTER DEFAULT PRIVILEGES FOR ROLE b2b_lending_owner IN SCHEMA public GRANT USAGE ON SEQUENCES TO b2b_lending_app;

\connect b2b_payment
ALTER SCHEMA public OWNER TO b2b_payment_owner;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO b2b_payment_app;
-- New tables are append-only for the app. A migration must grant UPDATE or DELETE where a table needs it.
ALTER DEFAULT PRIVILEGES FOR ROLE b2b_payment_owner IN SCHEMA public GRANT SELECT, INSERT ON TABLES TO b2b_payment_app;
ALTER DEFAULT PRIVILEGES FOR ROLE b2b_payment_owner IN SCHEMA public GRANT USAGE ON SEQUENCES TO b2b_payment_app;

\connect b2b_knowledge
ALTER SCHEMA public OWNER TO b2b_knowledge;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
CREATE EXTENSION IF NOT EXISTS vector;

\connect keycloak
ALTER SCHEMA public OWNER TO keycloak;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
