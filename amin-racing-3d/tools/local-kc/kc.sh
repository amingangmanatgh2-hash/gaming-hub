#!/bin/bash
# usage: FLAVOR=direct|myket tools/local-kc/kc.sh   (type-checks main + flavor sources)
TC=~/.cache/tc
export JAVA_HOME=$TC/jdk/jdk4py/java-runtime; export PATH=$JAVA_HOME/bin:$PATH
HERE=$(cd $(dirname $0); pwd); APP=$HERE/../../app; FL=${FLAVOR:-direct}
OUT=/tmp/kcout-$FL; rm -rf $OUT; mkdir -p $OUT/gen $OUT/cls
python3 $HERE/genr.py $APP/src/main/res $OUT/gen
cat > $OUT/gen/com/amin/racing3d/BuildConfig.java <<J
package com.amin.racing3d;
public final class BuildConfig { public static final boolean DEBUG=true; public static final String APPLICATION_ID="com.amin.racing3d"; public static final String BUILD_TYPE="debug"; public static final String FLAVOR="$FL"; public static final int VERSION_CODE=4; public static final String VERSION_NAME="1.0.0"; public static final String UPDATE_CHANNEL="$FL"; public static final String UPDATE_MANIFEST_URL=""; public static final String GIFT_API_URL=""; public static final String INTERNAL_VERSION=""; }
J
SRC=$(find $APP/src/main/java $APP/src/$FL/java \( -name '*.kt' -o -name '*.java' \) 2>/dev/null)
$TC/package/bin/kotlinc -J-Xmx3g -nowarn -jvm-target 17 -cp $TC/android.jar $SRC $(find $OUT/gen -name '*.java') -d $OUT/cls 2>&1 | grep -E 'error:' -A2 | head -80
echo "exit=${PIPESTATUS[0]}"
