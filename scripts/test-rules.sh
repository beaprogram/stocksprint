#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
scratch="$(mktemp -d)"
trap 'rm -rf "$scratch"' EXIT
javac --release 17 -d "$scratch" src/dev/beaprogram/stocksprint/CountRules.java tests/CountRulesTest.java
java -ea -cp "$scratch" CountRulesTest
