#!/bin/sh
# Checks the formatting of Kotlin and shell sources.
# Usage: scripts/check-style.sh [--fix]
set -eu

KTFMT_VERSION=0.64
KTFMT_SHA256=5b3d5286fd2defcc7dc8e28c21ddf156cc6b2d8682bdcd929ce4333e7a6201f2
KTFMT_JAR=${KTFMT_JAR:-$HOME/.local/share/ktfmt/ktfmt-$KTFMT_VERSION.jar}

fail() {
    echo "Error: $1" >&2
    exit 1
}

list_sources() {
    git ls-files --cached --others --exclude-standard -- "$@"
}

require_ktfmt() {
    [ -f "$KTFMT_JAR" ] || fail "ktfmt $KTFMT_VERSION not found at $KTFMT_JAR (see README.md)."
    echo "$KTFMT_SHA256  $KTFMT_JAR" | sha256sum --check --quiet || fail "unexpected ktfmt checksum."
}

run_ktfmt() {
    list_sources '*.kt' '*.kts' |
        xargs java -Xmx256m -jar "$KTFMT_JAR" --kotlinlang-style "$@"
}

check_kotlin() {
    require_ktfmt
    if [ "$mode" = fix ]; then
        run_ktfmt
    else
        run_ktfmt --dry-run --set-exit-if-changed
    fi
}

check_shell() {
    shfmt_action=-d
    [ "$mode" != fix ] || shfmt_action=-w
    list_sources '*.sh' | xargs shfmt -i 4 -ci "$shfmt_action"
    list_sources '*.sh' | xargs shellcheck
}

case "${1:-}" in
    '') mode=check ;;
    --fix) mode=fix ;;
    *) fail "unknown option: $1" ;;
esac

cd "$(dirname "$0")/.."
check_kotlin
check_shell
echo "Style check passed."
