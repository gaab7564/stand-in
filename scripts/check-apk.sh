#!/bin/sh
# Checks that a built APK cannot use the network and contains the Xposed entry point.
# Usage: scripts/check-apk.sh APK
set -eu

fail() {
    echo "Error: $1" >&2
    exit 1
}

[ $# -eq 1 ] || fail "usage: scripts/check-apk.sh APK"
AAPT2=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches" -name aapt2 -type f -perm -u+x | head -n 1)
[ -n "$AAPT2" ] || fail "aapt2 not found. Build the app first."

permissions=$("$AAPT2" dump permissions "$1")
echo "$permissions"
case "$permissions" in
    *android.permission.INTERNET* | *ACCESS_NETWORK_STATE*) fail "the APK can use the network." ;;
esac

python3 -I - "$1" <<'PYTHON' || fail "the Xposed entry point is missing."
import sys
import zipfile

with zipfile.ZipFile(sys.argv[1]) as apk:
    entry = apk.read("META-INF/xposed/java_init.list").decode().strip()
    descriptor = ("L" + entry.replace(".", "/") + ";").encode()
    dex = [name for name in apk.namelist() if name.endswith(".dex")]
    sys.exit(not any(descriptor in apk.read(name) for name in dex))
PYTHON
echo "APK check passed."
