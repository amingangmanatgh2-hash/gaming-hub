#!/bin/bash
# Downloads a standalone Kotlin compiler + JDK + android.jar into ~/.cache/tc so the
# app sources can be type-checked without the Android SDK/Gradle (CI still does the real build).
set -e
TC=~/.cache/tc; mkdir -p $TC; cd $TC
[ -x package/bin/kotlinc ] || { npm pack kotlin-compiler@2.0.21 >/dev/null 2>&1; tar xzf kotlin-compiler-2.0.21.tgz; }
if [ ! -x jdk/jdk4py/java-runtime/bin/java ]; then
  pip download --no-deps --only-binary=:all: --platform manylinux2014_x86_64 -d py jdk4py >/dev/null 2>&1
  python3 -m zipfile -e py/jdk4py-*.whl jdk
fi
[ -s android.jar ] || gh api repos/Sable/android-platforms/git/blobs/2d6652edf0fb6046a23638f3a2f2c6246c745b08 -H "Accept: application/vnd.github.raw" > android.jar
chmod +x package/bin/* jdk/jdk4py/java-runtime/bin/* jdk/jdk4py/java-runtime/lib/jspawnhelper 2>/dev/null || true
echo "toolchain ready in $TC"
