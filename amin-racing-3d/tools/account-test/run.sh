#!/usr/bin/env bash
# Real end-to-end test of the game's account / cloud-save client against a fresh local gift server.
#   bash tools/local-kc/kc.sh && bash tools/account-test/run.sh
# Needs the toolchain (tools/local-kc/setup.sh), node and npm.
set -e -o pipefail
here="$(cd "$(dirname "$0")" && pwd)"
TC=~/.cache/tc; export JAVA_HOME=$TC/jdk/jdk4py/java-runtime; export PATH=$JAVA_HOME/bin:$PATH
app=/tmp/kcout-${FLAVOR:-direct}/cls
[ -d "$app" ] || { echo "run tools/local-kc/kc.sh first"; exit 2; }
out=/tmp/account-test; mkdir -p $out
# Android's built-in org.json is replaced by stubs/Json.kt (the JVM has none)
rm -rf $out/stubs $out/test; mkdir -p $out/stubs $out/test
$TC/package/bin/kotlinc -nowarn -jvm-target 17 "$here"/stubs/*.kt -d $out/stubs 2>&1 | grep -E 'error' -A2 || true
$TC/package/bin/kotlinc -nowarn -jvm-target 17 -Xfriend-paths=$app -cp "$app:$out/stubs:$TC/android.jar" "$here/AccountE2ETest.kt" -d $out/test 2>&1 | grep -E 'error' -A2 || true
srv="$here/../../../amin-racing-gift-codes"
if [ -z "$BASE" ]; then
  ( cd "$srv" && [ -d node_modules ] || npm ci --silent )
  ( cd "$srv" && rm -rf .wrangler && { [ -f .dev.vars ] || echo 'ADMIN_PASSWORD="local-test-password-123"' > .dev.vars; }
    npx wrangler d1 migrations apply DB --local >/dev/null 2>&1 )
  ( cd "$srv" && exec npx wrangler dev --local --port 8799 --ip 127.0.0.1 >/tmp/account-test/server.log 2>&1 ) &
  SRV=$!; trap 'kill $SRV 2>/dev/null; pkill -f "wrangler dev --local --port 8799" 2>/dev/null || true' EXIT
  for i in $(seq 1 60); do curl -s http://127.0.0.1:8799/v1/config >/dev/null 2>&1 && break; sleep 1; done
  BASE=http://127.0.0.1:8799
fi
java -Dstdout.encoding=UTF-8 -Dfile.encoding=UTF-8 -cp "$out/stubs:$out/test:$app:$TC/package/lib/kotlin-stdlib.jar:$TC/android.jar" \
  com.amin.racing3d.core.account.AccountE2ETestKt "$BASE" "${ADMIN_PASSWORD:-local-test-password-123}"
