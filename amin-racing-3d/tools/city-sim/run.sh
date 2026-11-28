#!/usr/bin/env bash
# JVM checks for City / CitySim. Needs KOTLIN_LIB, ANDROID_JAR, JAVA (see tools/drift-sim/run.sh).
set -e -o pipefail
here="$(cd "$(dirname "$0")" && pwd)"
src="$here/../../app/src/main/java/com/amin/racing3d"
cls="${TMPDIR:-/tmp}/city-sim-classes"; rm -rf "$cls"; mkdir -p "$cls"
L="$KOTLIN_LIB"
"$JAVA" -Xmx2g -cp "$L/kotlin-compiler.jar:$L/kotlin-stdlib.jar:$L/trove4j.jar:$L/kotlin-reflect.jar:$L/kotlin-script-runtime.jar:$L/annotations-13.0.jar" \
  org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-jdk -nowarn -jvm-target 1.8 -cp "$ANDROID_JAR:$L/kotlin-stdlib.jar" -d "$cls" \
  "$src/game/City.kt" "$src/game/CitySim.kt" "$src/core/Lang.kt" "$here/CityCheck.kt" 2>&1 | grep -v '^WARNING' || true
"$JAVA" -Dstdout.encoding=UTF-8 -cp "$cls:$L/kotlin-stdlib.jar:$ANDROID_JAR" CityCheckKt
