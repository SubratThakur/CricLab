#!/usr/bin/env bash
# Local APK builder. Uses only installed tools. Keep signing material out of source control.
set -euo pipefail
cd "$(dirname "$0")"
studio="${STUDIO_HOME:-/Applications/Android Studio.app/Contents}"
export JAVA_HOME="${JAVA_HOME:-$studio/jbr/Contents/Home}"
export PATH="$JAVA_HOME/bin:$PATH"
sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
bt="$sdk/build-tools/${BUILD_TOOLS:-36.0.0}"
platform="$sdk/platforms/${PLATFORM:-android-37.0}/android.jar"
k="${KOTLIN_HOME:-$studio/plugins/Kotlin/kotlinc}"
src=app/src/main
pkg=org.netpractice.app
out="${OUT:-$PWD/build}"
mkdir -p "$out"
out="$(cd "$out" && pwd)"
tmp="$(mktemp -d "$out/build.XXXXXXXX")"
trap 'rm -rf "$tmp"' EXIT
if [[ "${1:-}" == test ]]; then
    app="$src/java/org/netpractice/app"
    "$k/bin/kotlinc" \
        "$app"/{CaptureStability,DiagnosticLog,ReplayOutcome,PracticeGoals,PracticeOverview,MatchScorebook,HeldOutEvaluation,ShotMetrics,ShotReview,WeightTransfer,CameraGuide,ShotCalibration,MatchLearning,MatchLedger,MountCheck,CaptureRates,AvcBuffer,DeliveryGate,SessionStore,SessionTools,StanceMatcher,ImpactDetection,Scoring,FieldTestStore,FieldTestReport,WagonWheelGeometry,HighlightsPlan}.kt \
        "$app"/{Wicket,WicketFraming,WicketBox,WicketDetector,Trajectory,BallProfile,BallBatTracker,AnalysisCodec,MotionFrame,PoseFrame}.kt \
        "$app"/{Technique,TechniqueMetrics,CricketClassifier,CricketWeights}.kt \
        tests/*.kt -d "$tmp/test.jar"
    for suite in CaptureStabilityTest DiagnosticLogTest ReplayOutcomeTest PracticeGoalsTest PracticeOverviewTest ShotMetricsTest WeightTransferTest ShotReviewTest CameraGuideTest MotionFrameTest ShotCalibrationTest HomeTest StorageTest MatchLearningTest VerificationTest CaptureRatesTest CricketClassifierTest TechniqueTest TechniqueMetricsTest PoseStorageTest VisionStoreTest \
        TrajectoryTest BallBatTrackerTest WicketTest WicketFramingTest WicketBoxTest WicketDetectorTest ScoringTest BufferTest StanceTest ImpactDetectionTest FieldTestTest HighlightsTest FieldSessionTest CallsAndFiltersTest MatchScorebookTest SessionToolsTest; do
        java -cp "$tmp/test.jar:$k/lib/kotlin-stdlib.jar" "org.netpractice.app.${suite}Kt"
    done
    exit 0
fi
# Gradle normally supplies the manifest namespace and version.
awk -v pkg="$pkg" 'NR==1{sub(/>$/, " package=\"" pkg "\" android:versionCode=\"41\" android:versionName=\"0.41.0\">")} {print}' "$src/AndroidManifest.xml" > "$tmp/AndroidManifest.xml"
test -s "$src/java/org/netpractice/app/MainActivity.kt"
"$bt/aapt2" compile --dir "$src/res" -o "$tmp/res.zip"
"$bt/aapt2" link -I "$platform" --manifest "$tmp/AndroidManifest.xml" --min-sdk-version 26 --target-sdk-version 35 -A "$src/assets" -o "$tmp/app.apk" "$tmp/res.zip"
unzip -p app/libs/litert-1.4.1.aar classes.jar > "$tmp/litert.jar"
unzip -p app/libs/litert-api-1.4.1.aar classes.jar > "$tmp/litert-api.jar"
unzip -q app/libs/litert-1.4.1.aar 'jni/*/*.so' -d "$tmp"
mv "$tmp/jni" "$tmp/lib"
"$k/bin/kotlinc" "$src/java" -cp "$platform:$tmp/litert.jar:$tmp/litert-api.jar" -jvm-target 1.8 -d "$tmp/code.jar"
java -cp "$studio/plugins/android/lib/r8.jar" com.android.tools.r8.D8 --min-api 26 --lib "$platform" --output "$tmp" "$tmp/code.jar" "$tmp/litert.jar" "$tmp/litert-api.jar" "$k/lib/kotlin-stdlib.jar"
(cd "$tmp" && zip -q app.apk classes*.dex lib/*/*.so)
"$bt/zipalign" -f 4 "$tmp/app.apk" "$tmp/aligned.apk"
# Reuse this Mac workspace's earlier test signer for data-preserving APK updates.
key="$out/local-test.jks"
if [[ -n "${CRICLABS_KEYSTORE:-}" ]]; then
    key="$CRICLABS_KEYSTORE"
    [[ -f "$key" ]] || { echo "Missing CRICLABS_KEYSTORE. Restore your original local test key."; exit 1; }
elif [[ -f "$PWD/../../work/build/local-test.jks" && "$(cd .. && basename "$PWD")" == outputs ]]; then
    key="$PWD/../../work/build/local-test.jks"
fi
if [[ ! -f "$key" ]]; then
    (umask 077; keytool -genkeypair -keystore "$key" -storepass android -keypass android -alias test -keyalg RSA -keysize 2048 -validity 3650 -dname "CN=Net Practice Local Test")
fi
apk="$out/NetPractice.apk"
"$bt/apksigner" sign --ks "$key" --ks-pass pass:android --out "$apk" "$tmp/aligned.apk"
"$bt/apksigner" verify --verbose "$apk"
"$bt/aapt2" dump badging "$apk" | awk 'NR <= 15'
permissions="$("$bt/aapt2" dump permissions "$apk" | awk -F"'" '/uses-permission/{print $2}')"
[[ "$permissions" == $'android.permission.CAMERA\nandroid.permission.RECORD_AUDIO' ]] || { echo "Unexpected permissions: $permissions"; exit 1; }
echo "Verified camera + microphone only APK: $apk"
