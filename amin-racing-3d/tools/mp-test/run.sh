#!/bin/bash
# Real UDP loopback test of the local multiplayer protocol (host + clients on 127.0.0.1).
# Needs the toolchain from tools/local-kc/setup.sh. Android classes are replaced by tiny JVM stubs.
TC=~/.cache/tc
export JAVA_HOME=$TC/jdk/jdk4py/java-runtime; export PATH=$JAVA_HOME/bin:$PATH
HERE=$(cd $(dirname $0); pwd); SRC=$HERE/../../app/src/main/java/com/amin/racing3d
OUT=/tmp/mp-test; rm -rf $OUT; mkdir -p $OUT
$TC/package/bin/kotlinc -J-Xmx2g -nowarn -jvm-target 17 \
  $HERE/stubs/*.kt $HERE/../account-test/stubs/Json.kt $SRC/net/*.kt $SRC/game/City.kt $HERE/MpLoopbackTest.kt -d $OUT 2>&1 | grep -E 'error' -A2
java -Dstdout.encoding=UTF-8 -Dfile.encoding=UTF-8 -cp $OUT:$TC/package/lib/kotlin-stdlib.jar com.amin.racing3d.net.MpLoopbackTestKt
