# ============================================================================
# PRODUCTION SECRETS - TEMPLATE
#
# 1. Copy this file to  prod-secrets.ps1
# 2. Fill in the real values below
# 3. NEVER commit prod-secrets.ps1 (it is already in .gitignore)
#
# This file is dot-sourced by deploy-prod.ps1, so each line sets an
# environment variable that Spring reads via ${APP_DB_PASSWORD} etc.
# ============================================================================

# --- Database (required) ---------------------------------------------------
$env:APP_DB_URL       = "jdbc:postgresql://your-prod-db:5432/Competency"
$env:APP_DB_USERNAME  = "competency_app"
$env:APP_DB_PASSWORD  = "REPLACE_WITH_SECURE_PASSWORD"

# --- Optional overrides ----------------------------------------------------
# Bind address (defaults to 0.0.0.0 in the prod profile)
# $env:APP_SERVER_ADDRESS = "0.0.0.0"

# Initial admin account - only used on FIRST run when no users exist.
# Remove these after the admin account has been created.
# $env:APP_ADMIN_USERNAME = "admin"
# $env:APP_ADMIN_PASSWORD = "REPLACE_WITH_STRONG_PASSWORD"
