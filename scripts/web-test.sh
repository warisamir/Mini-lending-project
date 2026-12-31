#!/usr/bin/env bash
# Checks the types of the website, runs its tests and builds it. Needs Node 22.
set -euo pipefail
cd "$(dirname "$0")/../web"
[[ -d node_modules ]] || npm ci --ignore-scripts --no-fund
npm run build
! grep -rlq "preview-APPLICANT" dist || { echo "FAIL: sample data is part of the real build" >&2; exit 1; }
npm test
