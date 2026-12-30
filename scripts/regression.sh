#!/usr/bin/env bash
# Runs every test suite at the same time. Must pass before each push. Needs Docker, Java 17 and Maven.
set -uo pipefail
cd "$(dirname "$0")/.."

logs="$(mktemp -d)"
docker build -q -t lending-loan-service:local loan-service >/dev/null || { echo "FAIL: image build"; exit 1; }

declare -A suites=(
    [loan-service]="mvn -B -f loan-service/pom.xml test"
    [infrastructure]="bash scripts/infra-test.sh"
    [end-to-end]="bash scripts/e2e-test.sh"
)
declare -A pids
for name in "${!suites[@]}"; do
    ${suites[$name]} >"$logs/$name.log" 2>&1 &
    pids[$name]=$!
done

failed=0
for name in "${!pids[@]}"; do
    if wait "${pids[$name]}"; then
        echo "PASS  $name"
    else
        failed=1
        echo "FAIL  $name"
        grep -E 'FAIL|ERROR|Tests run' "$logs/$name.log" | head -20
        echo "      full log: $logs/$name.log"
    fi
done
exit $failed
