#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
javac -encoding UTF-8 -d "$tmp" app/src/main/java/br/com/nexus/performance/FrameSampler.java tests/FrameSamplerTest.java
java -cp "$tmp" br.com.nexus.performance.FrameSamplerTest
