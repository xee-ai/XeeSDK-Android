#!/usr/bin/env bash
# The example app on a running emulator against the local server (server/examples/android_e2e.rs): open the paywall, buy
# with the fake store, and check access came from the server. Google is faked at both ends, so this proves the SDK and the
# server work together, not that Google answers as its documents say. Exit 0 when access turned on.
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}"
ADB="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb"
OUT="${1:-build/e2e}"
mkdir -p "$OUT"

dump() { "$ADB" exec-out uiautomator dump /dev/tty 2>/dev/null | sed 's/UI hierchary dumped.*//'; }
tap_text() {
  local bounds
  bounds=$(dump | python3 -c "
import re,sys
x=sys.stdin.read()
m=[n for n in re.findall(r'<node [^>]*>',x) if '$1' in n]
b=re.search(r'bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',m[0])
print((int(b[1])+int(b[3]))//2,(int(b[2])+int(b[4]))//2)")
  "$ADB" shell input tap $bounds
}
wait_text() {
  for _ in $(seq 1 40); do
    dump | grep -q "$1" && return 0
    sleep 1
  done
  echo "FAIL: \"$1\" never appeared"; dump | grep -o 'text="[^"]*"' | head -20
  return 1
}

./gradlew --no-daemon -q :example:assembleDebug -PxeeKey=xee_example -PxeeServer=http://10.0.2.2:8787 -PfakeBilling=true
"$ADB" uninstall ai.xee.example >/dev/null 2>&1 || true
"$ADB" install -r example/build/outputs/apk/debug/example-debug.apk >/dev/null
"$ADB" shell am start -n ai.xee.example/.MainActivity >/dev/null

wait_text "Status: Ready"
wait_text "Access: FREE"
wait_text "Buy premium_play"
"$ADB" exec-out screencap -p > "$OUT/1-paywall.png"
tap_text "Buy premium_play"
wait_text "Purchase checked"
wait_text "Access: PREMIUM"
"$ADB" exec-out screencap -p > "$OUT/2-premium.png"
tap_text "Restore"
wait_text "Status: Restored"
wait_text "Access: PREMIUM"
echo "e2e ok"
