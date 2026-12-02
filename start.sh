#!/bin/bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
BACKEND_PID=""

cleanup() {
  if [[ -n "$BACKEND_PID" ]]; then
    kill "$BACKEND_PID" 2>/dev/null || true
    wait "$BACKEND_PID" 2>/dev/null || true
  fi
}
trap cleanup EXIT INT TERM

# Start backend API
(cd "$ROOT/backend" && npm run dev) &
BACKEND_PID=$!

# Start frontend dev server on the exposed port
cd "$ROOT/frontend"
npm run dev
