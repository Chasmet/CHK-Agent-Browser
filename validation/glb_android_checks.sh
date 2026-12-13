#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

# Collect real, synthetic-fixture pixels before emulator-runner stops Android,
# including on failure. Always return the original Gradle test result.
collect_glb_proof() {
    glb_test_status=$?
    trap - EXIT
    set +e
    mkdir -p app/build/glb-proof
    adb logcat -d > app/build/glb-proof/logcat.txt 2>&1
    adb exec-out run-as com.chk.agentbrowser.debug tar -C cache -cf - glb-proof > app/build/glb-proof/private-cache.tar 2> app/build/glb-proof/private-cache-error.txt
    adb pull /data/local/tmp/chk-glb-proof app/build/glb-proof/frames
    exit "$glb_test_status"
}
trap collect_glb_proof EXIT
./gradlew --no-daemon :app:connectedDebugAndroidTest \
    -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true \
    -Pandroid.testInstrumentationRunnerArguments.class=com.chk.agentbrowser.GlbViewerIntegrationTest
