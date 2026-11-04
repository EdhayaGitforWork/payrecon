-- Initialize databases and vector extension
CREATE DATABASE payrecon_cases;

\c payrecon_cases;
CREATE EXTENSION IF NOT EXISTS vector;
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

\c payrecon_ledger;
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";
