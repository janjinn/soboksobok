#!/usr/bin/env bash
set -euo pipefail
# Reuse the isolated server lifecycle; never connect to the application database.
export SOBOK_IT_TESTS=WithdrawalDatabaseIntegrationTests
exec bash "$(dirname "$0")/test-transaction-integration.sh" "$@"
