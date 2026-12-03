#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
scratch="$(mktemp -d)"
trap 'rm -rf "$scratch"' EXIT
javac --release 17 -d "$scratch" src/dev/beaprogram/stocksprint/CountRules.java tests/CountRulesTest.java src/dev/beaprogram/stocksprint/InventoryCsv.java tests/InventoryCsvTest.java
java -ea -cp "$scratch" CountRulesTest
java -ea -cp "$scratch" dev.beaprogram.stocksprint.InventoryCsvTest
