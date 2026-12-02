#!/usr/bin/env bash
set -euo pipefail

cd "$(git rev-parse --show-toplevel)"

echo "===== Git Status ====="
git status --short --branch

echo "===== Recent Commits ====="
git log -5 --oneline

echo "===== Diff Check ====="
git diff --check

echo "===== Java ====="
java -version

echo "===== Node.js ====="
node --version

echo "===== npm ====="
npm --version

echo "===== Docker ====="
docker --version

echo "===== Docker Compose ====="
docker compose version

echo "===== Compose Status ====="
docker compose ps

echo "===== Compose Validation ====="
docker compose config --quiet