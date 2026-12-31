#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
./gradlew clean bootJar test
node tools/run-workflow.mjs
