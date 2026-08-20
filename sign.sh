#!/usr/bin/env bash
#
# Build and sign the Moneydance extension on macOS or Linux.
#
#   ./sign.sh                  build and sign, prompting for the key passphrase
#   ./sign.sh --generate-key   create a signing key first, if there isn't one
#   ./sign.sh --no-clean       skip the clean, for a quicker rebuild
#
# The passphrase can also come from MD_KEY_PASSPHRASE, and an alternative
# devkit directory from MD_DEVKIT_DIR.

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PLUGIN_DIR="$REPO_ROOT/plugin"
PROPERTIES="$PLUGIN_DIR/gradle.properties"

GENERATE_KEY=0
CLEAN_TASK="clean"

die() { printf '\nError: %s\n' "$1" >&2; exit 1; }
step() { printf '\n== %s\n' "$1"; }

while [ $# -gt 0 ]; do
    case "$1" in
        --generate-key) GENERATE_KEY=1 ;;
        --no-clean) CLEAN_TASK="" ;;
        -h|--help) sed -n '3,11p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; exit 0 ;;
        *) die "unknown option: $1" ;;
    esac
    shift
done

# --- Settings come from gradle.properties, so this script and the build agree.
prop() {
    awk -F= -v key="$1" '$1 == key { sub(/\r$/, "", $2); gsub(/^[ \t]+|[ \t]+$/, "", $2); print $2 }' "$PROPERTIES"
}

[ -f "$PROPERTIES" ] || die "$PROPERTIES not found. Run this from a checkout of the repository."

EXT_ID="$(prop ext_id)"
KEY_FILE="$(prop privkeyfile)"
KEY_ID="$(prop privkeyid)"
MXT="$PLUGIN_DIR/dist/$EXT_ID.mxt"

command -v java >/dev/null 2>&1 || die "java was not found on the PATH. A JDK 17 or newer is needed."

# --- Find a devkit. The build wants the current API: an older devkit will not
# --- compile, and the installed application carries the same classes.
API_MARKER="com/infinitekind/moneydance/model/NetWorthCalculator.class"

# A subshell with pipefail off: grep -q closes the pipe as soon as it matches,
# which would otherwise fail the pipeline on unzip's broken pipe.
zip_contains() ( set +o pipefail; unzip -l "$1" 2>/dev/null | grep -q -- "$2" )

has_current_api() {
    [ -f "$1" ] && zip_contains "$1" "$API_MARKER"
}

find_model_jar() {
    for dir in "$@"; do
        [ -n "$dir" ] || continue
        for name in moneydance-dev.jar moneydance.jar; do
            if has_current_api "$dir/$name"; then printf '%s' "$dir"; return 0; fi
        done
    done
    return 1
}

DEVKIT_DIR="$(find_model_jar \
    "${MD_DEVKIT_DIR:-}" \
    "$PLUGIN_DIR/lib/moneydance-devkit-5.1/lib" \
    "$PLUGIN_DIR/lib" \
    "/Applications/Moneydance.app/Contents/Java" || true)"

if [ -z "$DEVKIT_DIR" ]; then
    die "no Moneydance model JAR with the current API was found.
  Looked in: \${MD_DEVKIT_DIR}, plugin/lib/moneydance-devkit-5.1/lib, plugin/lib,
  and /Applications/Moneydance.app/Contents/Java.
  The plugin uses API added after the public 5.1 devkit, so an older copy will not
  compile. Install Moneydance, or put a current devkit in plugin/lib/. See
  docs/development.md."
fi

case "$DEVKIT_DIR" in
    /Applications/Moneydance.app/*)
        printf 'Building against the installed Moneydance, which carries the current API.\n' ;;
    *)
        printf 'Building against the devkit in %s\n' "$DEVKIT_DIR" ;;
esac

# --- The signing tool itself always comes from the devkit you downloaded; the
# --- installed application does not ship it.
find_admin_jar() {
    for dir in "$@"; do
        [ -n "$dir" ] || continue
        [ -f "$dir/extadmin.jar" ] && { printf '%s' "$dir/extadmin.jar"; return 0; }
    done
    return 1
}

ADMIN_JAR="$(find_admin_jar \
    "${MD_DEVKIT_DIR:-}" \
    "$PLUGIN_DIR/lib/moneydance-devkit-5.1/lib" \
    "$PLUGIN_DIR/lib" || true)"

if [ -z "$ADMIN_JAR" ]; then
    die "extadmin.jar was not found in plugin/lib/. It holds the signing tool and is
  part of the Moneydance devkit: https://infinitekind.com/developer"
fi

# --- Signing key.
KEY_PATH="$PLUGIN_DIR/$KEY_FILE"
if [ ! -f "$KEY_PATH" ]; then
    printf '\nNo signing key at plugin/%s.\n' "$KEY_FILE"
    printf 'A key is what identifies you as the publisher of this extension. If you have\n'
    printf 'signed releases on another machine, copy that %s (and pub_key) into plugin/\n' "$KEY_FILE"
    printf 'instead of making a new one — a new key looks like a different publisher to\n'
    printf 'Moneydance, and users get the unknown-signature warning again.\n'

    if [ "$GENERATE_KEY" != "1" ]; then
        printf '\nRe-run with --generate-key to create one.\n'
        exit 1
    fi
fi

# --- Passphrase. Piped rather than typed, so it is never echoed to the terminal.
PASSPHRASE="${MD_KEY_PASSPHRASE:-}"
if [ -z "$PASSPHRASE" ]; then
    printf '\n'
    read -rsp "Passphrase for the signing key: " PASSPHRASE
    printf '\n'
fi
[ -n "$PASSPHRASE" ] || die "no passphrase given."

# Prefer the wrapper script, falling back to the wrapper jar for a checkout that
# has not got one. A function rather than a variable, so paths with spaces work.
run_gradle() {
    if [ -x "$PLUGIN_DIR/gradlew" ]; then
        "$PLUGIN_DIR/gradlew" "$@"
    else
        java -cp "$PLUGIN_DIR/gradle/wrapper/gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain "$@"
    fi
}

cd "$PLUGIN_DIR"

if [ ! -f "$KEY_PATH" ]; then
    step "Generating a signing key"
    printf '%s\n%s\n' "$PASSPHRASE" "$PASSPHRASE" \
        | run_gradle --no-daemon --console=plain genKeys -Pdevkit_dir="$DEVKIT_DIR" \
        || die "key generation failed."
    [ -f "$KEY_PATH" ] || die "key generation reported success but plugin/$KEY_FILE is not there."
    printf 'Created plugin/%s and plugin/pub_key. Keep them: they are not in git, and\n' "$KEY_FILE"
    printf 'losing them means future releases are signed by a different publisher.\n'
fi

# A build that gets as far as packaging leaves an unsigned archive in dist/. If
# signing then fails, that file is removed, so nothing can pick it up later and
# ship it thinking it was signed.
discard_unsigned() {
    if [ -f "$MXT" ] && ! zip_contains "$MXT" 'signature.dict'; then
        rm -f "$MXT"
        printf 'Removed the unsigned %s.\n' "$MXT" >&2
    fi
}

step "Building and signing"
# KeyAdmin reads the passphrase from standard input; the daemon is off so that it
# reaches the signing process rather than a background build.
if ! printf '%s\n%s\n' "$PASSPHRASE" "$PASSPHRASE" \
    | run_gradle --no-daemon --console=plain $CLEAN_TASK signExt -Pdevkit_dir="$DEVKIT_DIR"; then
    discard_unsigned
    die "the build or the signing step failed. Nothing was published."
fi

# --- Signing is what puts signature.dict inside the archive. Without that check a
# --- failed signature would leave an unsigned .mxt sitting in dist/ looking fine.
[ -f "$MXT" ] || die "$MXT was not produced."

if ! zip_contains "$MXT" 'signature.dict'; then
    discard_unsigned
    die "the archive was built but not signed, so it has been removed.
  Check the passphrase and that plugin/$KEY_FILE matches key id $KEY_ID."
fi

SIZE="$(cd "$(dirname "$MXT")" && wc -c < "$(basename "$MXT")" | tr -d ' ')"

step "Signed"
printf '  %s (%s bytes)\n' "$MXT" "$SIZE"
printf '\nTo install: Moneydance > Extensions > Manage Extensions > Add From File,\n'
printf 'choose that file, and accept the self-signed warning.\n'
