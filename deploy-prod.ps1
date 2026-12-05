# ============================================================================
# Production launcher
#
# Loads secrets from a local, git-ignored file and starts the app in the
# "prod" profile. This file contains NO secrets - it is safe to commit.
#
# Usage:
#   .\deploy-prod.ps1
#   .\deploy-prod.ps1 -JarPath C:\app\webapp.jar
#   .\deploy-prod.ps1 -SecretsFile C:\secrets\prod-secrets.ps1
# ============================================================================
param(
    [string]$JarPath     = "target\webapp-0.0.1-SNAPSHOT.jar",
    [string]$SecretsFile = "prod-secrets.ps1"
)

# --- Load secrets (dot-sourcing sets the env vars in this scope) -----------
if (-not (Test-Path $SecretsFile)) {
    Write-Error "Secrets file '$SecretsFile' not found. Copy prod-secrets.example.ps1 to '$SecretsFile' and fill in the values."
    exit 1
}
. $SecretsFile

# --- Validate required variables ------------------------------------------
$required = @("APP_DB_URL", "APP_DB_USERNAME", "APP_DB_PASSWORD")
$missing  = $required | Where-Object { [string]::IsNullOrWhiteSpace($env:$_) }
if ($missing) {
    Write-Error "Missing required variable(s): $($missing -join ', '). Set them in '$SecretsFile'."
    exit 1
}

# --- Validate jar ----------------------------------------------------------
if (-not (Test-Path $JarPath)) {
    Write-Error "Jar not found at '$JarPath'. Build it first (mvn package) or pass -JarPath."
    exit 1
}

# --- Run -------------------------------------------------------------------
$env:SPRING_PROFILES_ACTIVE = "prod"
Write-Host "Starting competency-management in the 'prod' profile..." -ForegroundColor Green
java -jar $JarPath
