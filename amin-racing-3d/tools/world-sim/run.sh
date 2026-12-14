#!/usr/bin/env bash
# Headless World crash test (every car x every mode). Uses the local toolchain from
# tools/local-kc/setup.sh and the classes compiled by tools/local-kc/kc.sh (FLAVOR=direct).
#   bash tools/local-kc/kc.sh && bash tools/world-sim/run.sh [carIds]
set -e -o pipefail
here="$(cd "$(dirname "$0")" && pwd)"
TC=~/.cache/tc; export JAVA_HOME=$TC/jdk/jdk4py/java-runtime; export PATH=$JAVA_HOME/bin:$PATH
app=/tmp/kcout-${FLAVOR:-direct}/cls
[ -d "$app" ] || { echo "run tools/local-kc/kc.sh first"; exit 2; }
out=/tmp/world-sim-cls; rm -rf "$out"; mkdir -p "$out"
$TC/package/bin/kotlinc -nowarn -jvm-target 17 -cp "$app:$TC/android.jar" "$here/WorldSim.kt" -d "$out" 2>&1 | grep -v '^warning' || true
java -cp "$out:$app:$TC/package/lib/kotlin-stdlib.jar:$TC/android.jar" WorldSimKt "$@"
