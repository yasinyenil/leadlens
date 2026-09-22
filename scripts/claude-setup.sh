#!/usr/bin/env bash
# Setup script for Claude Code cloud environments (and any fresh Linux box).
# Installs JDK 25 if missing. Node is expected to be present; Gradle comes from the wrapper.
set -euo pipefail
if ! java -version 2>&1 | grep -q '"25'; then
  echo "Installing Temurin JDK 25..."
  if command -v apt-get >/dev/null; then
    sudo apt-get update -y && sudo apt-get install -y wget apt-transport-https gpg
    wget -qO - https://packages.adoptium.net/artifactory/api/gpg/key/public | sudo gpg --dearmor -o /usr/share/keyrings/adoptium.gpg
    echo "deb [signed-by=/usr/share/keyrings/adoptium.gpg] https://packages.adoptium.net/artifactory/deb $(. /etc/os-release && echo $VERSION_CODENAME) main" | sudo tee /etc/apt/sources.list.d/adoptium.list
    sudo apt-get update -y && sudo apt-get install -y temurin-25-jdk
  else
    echo "No apt-get; install JDK 25 manually" >&2; exit 1
  fi
fi
java -version
node -v || echo "WARN: Node.js not found (need 24 LTS for the frontend)"
if [ -f backend/gradlew ]; then (cd backend && ./gradlew --version -q >/dev/null && echo "Gradle wrapper OK"); fi
if [ -f frontend/package-lock.json ]; then (cd frontend && npm ci --no-audit --no-fund); fi
