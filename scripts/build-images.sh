#!/usr/bin/env bash
# Builds the image of every service and of the website. The first service compiles them all; the others reuse that layer.
set -euo pipefail
cd "$(dirname "$0")/.."
for service in loan-service payment-service; do
    docker build -q -t "lending-$service:local" --build-arg "SERVICE=$service" . >/dev/null
done
docker build -q -t lending-web:local web >/dev/null
