#!/usr/bin/env bash
set -euo pipefail
# Actual concurrent API calls against a fresh, loopback-only MySQL instance. No AI.
export SOBOK_IT_TESTS=ConcurrentTransactionIntegrationTests
exec bash "$(dirname "$0")/test-transaction-integration.sh" "$@"
