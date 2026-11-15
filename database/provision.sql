-- Run manually as local DBA. Do not log the returned random passwords.
-- These are database identities, NOT application login accounts.
CREATE DATABASE ouc_academic CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'ouc_migrator'@'localhost' IDENTIFIED BY RANDOM PASSWORD;
CREATE USER 'ouc_app'@'localhost' IDENTIFIED BY RANDOM PASSWORD;
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES
    ON ouc_academic.* TO 'ouc_migrator'@'localhost';
-- No DROP/GRANT OPTION. Run runtime-grants.sql AFTER Flyway migrate.
