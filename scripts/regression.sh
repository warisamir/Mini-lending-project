#!/usr/bin/env bash
# Runs every test suite at the same time. Must pass before each push. Needs Docker, Java 17, Maven and Node 22.
set -uo pipefail
cd "$(dirname "$0")/.."

logs="$(mktemp -d)"

# The services run one after the other: on Windows, two test programs that open the Docker connection in the same instant
# can make one of them fail.
declare -A suites=(
    [services]="mvn -B test"
    [website]="bash scripts/web-test.sh"
    [infrastructure]="bash scripts/infra-test.sh"
    [end-to-end]="bash scripts/e2e-test.sh --build"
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
