#!/usr/bin/env bash
# Headless city-run test (checkpoints in the open city) (CitySim). Uses the local toolchain and the classes from tools/local-kc/kc.sh.
set -e -o pipefail
here="$(cd "$(dirname "$0")" && pwd)"
TC=~/.cache/tc; export JAVA_HOME=$TC/jdk/jdk4py/java-runtime; export PATH=$JAVA_HOME/bin:$PATH
app=/tmp/kcout-${FLAVOR:-direct}/cls
[ -d "$app" ] || { echo "run tools/local-kc/kc.sh first"; exit 2; }
out=/tmp/cityrun-sim-cls; rm -rf "$out"; mkdir -p "$out"
$TC/package/bin/kotlinc -nowarn -jvm-target 17 -cp "$app:$TC/android.jar" "$here/CityRunSim.kt" -d "$out" 2>&1 | grep -v '^warning' || true
java -Dstdout.encoding=UTF-8 -cp "$out:$app:$TC/package/lib/kotlin-stdlib.jar:$TC/android.jar" CityRunSimKt
