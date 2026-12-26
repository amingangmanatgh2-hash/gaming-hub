#!/bin/bash
# Online multiplayer end-to-end test: the game's network code against the real server code running
# locally (cd amin-racing-gift-codes && npx wrangler dev --local --port 8787). BASE overrides the URL.
TC=~/.cache/tc
export JAVA_HOME=$TC/jdk/jdk4py/java-runtime; export PATH=$JAVA_HOME/bin:$PATH
HERE=$(cd $(dirname $0); pwd); SRC=$HERE/../../app/src/main/java/com/amin/racing3d
OUT=/tmp/mp-online-test; rm -rf $OUT; mkdir -p $OUT
$TC/package/bin/kotlinc -J-Xmx2g -nowarn -jvm-target 17 \
  $HERE/stubs/*.kt $HERE/../account-test/stubs/Json.kt $SRC/net/*.kt $SRC/game/City.kt $HERE/MpOnlineTest.kt -d $OUT 2>&1 | grep -E 'error' -A2
BASE=${BASE:-http://127.0.0.1:8787} java -Dstdout.encoding=UTF-8 -Dfile.encoding=UTF-8 -cp $OUT:$TC/package/lib/kotlin-stdlib.jar com.amin.racing3d.net.MpOnlineTestKt
