#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
task_tmp=$(mktemp -d)
trap 'rm -rf "$task_tmp"' EXIT
javac -d "$task_tmp" app/src/main/java/com/chk/agentbrowser/RelayPolicy.java app/src/main/java/com/chk/agentbrowser/BrowserScripts.java validation/ScriptChecks.java
java -cp "$task_tmp" ScriptChecks "$task_tmp"
node validation/browser-checks.cjs "$task_tmp"
node --check app/src/main/assets/agent_keyboard.js
node validation/keyboard-checks.cjs
node --check app/src/main/assets/agent_vision.js
node validation/vision-checks.cjs
node validation/agent-viewport-checks.cjs
node --check app/src/main/assets/browser_upload_watch.js
node validation/test_browser_upload_watch.cjs

javac -d "$task_tmp" app/src/main/java/com/chk/agentbrowser/WorkspacePaths.java validation/WorkspacePathChecks.java
java -cp "$task_tmp" WorkspacePathChecks "$task_tmp/workspace"

browser_src=app/src/main/java/com/chk/agentbrowser
javac -d "$task_tmp" \
    "$browser_src/BrowserPolicy.java" "$browser_src/BrowserTabIndex.java" \
    "$browser_src/TransferLimits.java" "$browser_src/WorkspaceImportCheck.java" \
    "$browser_src/RangeResponse.java" "$browser_src/TransferMeter.java" \
    validation/CapacityPolicyChecks.java validation/BrowserTabIndexChecks.java \
    validation/WorkspaceImportChecks.java validation/RangeResponseChecks.java \
    validation/TransferMeterChecks.java
java -cp "$task_tmp" CapacityPolicyChecks
java -cp "$task_tmp" com.chk.agentbrowser.BrowserTabIndexChecks
java -cp "$task_tmp" com.chk.agentbrowser.WorkspaceImportChecks
java -cp "$task_tmp" com.chk.agentbrowser.RangeResponseChecks
java -cp "$task_tmp" com.chk.agentbrowser.TransferMeterChecks

node validation/test_scheduled_receipt.cjs

node validation/test_publication_upload_observation.cjs
node validation/test_draft_batch.cjs
node validation/test_youtube_shorts.cjs

javac -d "$task_tmp" "$browser_src/PdfCursor.java" validation/PdfCursorChecks.java
java -cp "$task_tmp" com.chk.agentbrowser.PdfCursorChecks

javac -d "$task_tmp" "$browser_src/SessionPowerPolicy.java" validation/SessionPowerChecks.java
java -cp "$task_tmp" com.chk.agentbrowser.SessionPowerChecks

javac -d "$task_tmp" "$browser_src/BrowserLoadQueue.java" validation/BrowserLoadQueueChecks.java
java -cp "$task_tmp" com.chk.agentbrowser.BrowserLoadQueueChecks

javac -d "$task_tmp" "$browser_src/DesktopGeometry.java" validation/DesktopGeometryChecks.java
java -cp "$task_tmp" com.chk.agentbrowser.DesktopGeometryChecks

javac -d "$task_tmp" "$browser_src/RelayPollSchedule.java" validation/RelayPollScheduleChecks.java
java -cp "$task_tmp" com.chk.agentbrowser.RelayPollScheduleChecks
