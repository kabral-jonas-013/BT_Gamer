#!/bin/bash
set -e
export JAVA_HOME=$HOME/workspace/tools/jdk17
export ANDROID_HOME=$HOME/workspace/tools/android-sdk
export PATH=$JAVA_HOME/bin:$PATH
BT=$ANDROID_HOME/build-tools/34.0.0
AJAR=$ANDROID_HOME/platforms/android-34/android.jar
cd "$(dirname "$0")"
rm -rf build && mkdir -p build/classes build/dex build/res-compiled
$BT/aapt2 compile --dir res -o build/res-compiled/res.zip
$BT/aapt2 link -o build/unsigned.apk -I $AJAR --manifest AndroidManifest.xml --java build/gen -A assets build/res-compiled/res.zip
[ -f libs/chesslib.jar ] || base64 -d libs/chesslib.jar.b64 > libs/chesslib.jar
[ -f libs/commons-lang3.jar ] || base64 -d libs/commons-lang3.jar.b64 > libs/commons-lang3.jar
find src build/gen -name '*.java' > build/sources.txt
$JAVA_HOME/bin/javac -encoding UTF-8 -source 8 -target 8 -bootclasspath $AJAR -cp libs/chesslib.jar:libs/commons-lang3.jar -d build/classes @build/sources.txt
$BT/d8 --lib $AJAR --min-api 24 --output build/dex $(find build/classes -name '*.class') libs/chesslib.jar libs/commons-lang3.jar
cd build/dex && zip -q ../unsigned.apk classes.dex && cd ../..
$BT/zipalign -f 4 build/unsigned.apk build/aligned.apk
if [ ! -f debug.keystore ]; then
  $JAVA_HOME/bin/keytool -genkeypair -keystore debug.keystore -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Stop Adedonha,C=BR"
fi
$BT/apksigner sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android --out build/stop-adedonha.apk build/aligned.apk
mkdir -p $HOME/workspace/your_files
cp build/stop-adedonha.apk $HOME/workspace/your_files/stop-adedonha.apk
echo "APK pronto"
