#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
jar=build/NoasabaSkyLobby.jar
javac -cp "$jar" -d "$tmp" tests/PrivateTest.java
java -ea -cp "$jar:$tmp" net.noasaba.skyblock.PrivateTest
python3 scripts/test-access.py
python3 scripts/test-portal.py
