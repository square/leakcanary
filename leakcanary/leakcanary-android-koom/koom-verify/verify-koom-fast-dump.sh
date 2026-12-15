#!/usr/bin/env bash
# Rebuilds KOOM's fork heap dumper from source and checks that the artifacts on Maven Central are
# the output of that source.
#
#   verify-koom-fast-dump.sh <version> <verification-file> [work-dir]
#
# Checks, for koom-fast-dump(-static), kwai-android-base(-static) and koom-monitor-base(-static): every file
# in the published AAR must be byte-identical to the rebuilt one. Native libraries can differ in
# their GNU build ID only. The build ID is a hash lld takes over the unstripped library, whose debug
# info carries the publisher's machine paths. AGP strips that debug info before packaging, so the
# build ID is the one thing that can't be reproduced. It's a note the dynamic linker never reads.
# Every other byte, code and data included, has to match.
#
# What it needs: git, curl, python3, JDK 11 (AGP 7.1 / Gradle 7.2), ANDROID_HOME. The NDK version
# is read from the published binaries and must be installed. The Gradle build may install CMake
# 3.18.1 into the SDK on first run.
#
# Exits 0 only when everything matches, after writing each artifact's SHA-256 to
# <verification-file>. A build that fails when the KOOM artifacts it resolves aren't listed there
# makes running this script part of every KOOM version bump. Commit the file with the bump.
set -euo pipefail

USAGE="usage: $0 <version> <verification-file> [work-dir]"
VERSION="${1:?$USAGE}"
VERIFICATION_FILE="${2:?$USAGE}"
[[ -d "$(dirname "$VERIFICATION_FILE")" ]] \
  || { echo "No directory for the verification file: $VERIFICATION_FILE" >&2; exit 2; }
HERE="$(cd "$(dirname "$0")" && pwd -P)"
OWNED_WORK=""
PENDING_VERIFICATION_FILE=""
cleanup() {
  [[ -z "$PENDING_VERIFICATION_FILE" ]] || rm -f "$PENDING_VERIFICATION_FILE"
  [[ -z "$OWNED_WORK" ]] || rm -rf "$OWNED_WORK"
}
trap cleanup EXIT
if [[ -n "${3:-}" ]]; then
  WORK="$3"
  mkdir -p "$WORK"
else
  WORK="$(mktemp -d "${TMPDIR:-/tmp}/koom-verify.XXXXXX")"
  OWNED_WORK="$WORK"
fi
# The build can see the checkout under a symlinked spelling too (/tmp vs /private/tmp on macOS).
SRC_LOGICAL="$(cd "$WORK" && pwd -L)/src"
WORK="$(cd "$WORK" && pwd -P)"
SRC="$WORK/src"
# The clone goes into an empty src. A src that's already there is someone else's, and stays as it is.
[[ ! -e "$SRC" ]] \
  || { echo "$SRC already exists. Pass a work dir without src, or remove it." >&2; exit 2; }
GROUP_PATH="com/kuaishou/koom"
CENTRAL="https://repo1.maven.org/maven2/$GROUP_PATH"
REPO="https://github.com/KwaiAppTeam/KOOM.git"
: "${ANDROID_HOME:?ANDROID_HOME must point to the Android SDK}"
JAVA_HOME="${KOOM_JAVA_HOME:-$(/usr/libexec/java_home -v 11 2>/dev/null || true)}"
[[ -n "$JAVA_HOME" ]] || { echo "JDK 11 not found, set KOOM_JAVA_HOME" >&2; exit 2; }
export JAVA_HOME

# artifactId | gradle project dir | AAR path relative to the project dir
ARTIFACTS=(
  "koom-fast-dump|koom-fast-dump|build/outputs/aar/koom-fast-dump-SharedCpp-release.aar"
  "koom-fast-dump-static|koom-fast-dump|build/outputs/aar/koom-fast-dump-StaticCpp-release.aar"
  "kwai-android-base|koom-common/kwai-android-base|build/outputs/aar/kwai-android-base-SharedCpp-release.aar"
  "kwai-android-base-static|koom-common/kwai-android-base|build/outputs/aar/kwai-android-base-StaticCpp-release.aar"
  "koom-monitor-base|koom-monitor-base|build/outputs/aar/koom-monitor-base-SharedCpp-release.aar"
  "koom-monitor-base-static|koom-monitor-base|build/outputs/aar/koom-monitor-base-StaticCpp-release.aar"
)
GRADLE_TASKS=(
  :koom-fast-dump:assembleSharedCppRelease
  :koom-fast-dump:assembleStaticCppRelease
  :koom-common:kwai-android-base:assembleSharedCppRelease
  :koom-common:kwai-android-base:assembleStaticCppRelease
  :koom-monitor-base:assembleSharedCppRelease
  :koom-monitor-base:assembleStaticCppRelease
)

# Downloaded and cloned content stays in its own directories; nothing is run from inside them
# except KOOM's own Gradle build, which is the thing being verified. The tools that read them live
# next to this script.
mkdir -p "$WORK/published"
echo "Work dir: $WORK"

echo "== Downloading $VERSION from Maven Central"
for entry in "${ARTIFACTS[@]}"; do
  id="${entry%%|*}"
  aar="$WORK/published/$id-$VERSION.aar"
  curl -sSf -o "$aar" "$CENTRAL/$id/$VERSION/$id-$VERSION.aar"
  expected="$(curl -sSf "$CENTRAL/$id/$VERSION/$id-$VERSION.aar.sha256" | tr -d '[:space:]')"
  actual="$(shasum -a 256 "$aar" | cut -d' ' -f1)"
  [[ "$expected" == "$actual" ]] || { echo "Checksum mismatch for $id" >&2; exit 1; }
  echo "  $id  sha256 $actual"
done

echo "== Reading build facts from the published binaries"
{ read -r UPSTREAM_ROOT; read -r NDK_RELEASE NDK_BUILD; } < <(python3 -I "$HERE/facts.py" "$WORK/published/koom-fast-dump-$VERSION.aar")
# Read from the artifact under test, and passed to the compiler below, so it has to look like a path.
[[ "$UPSTREAM_ROOT" =~ ^/[-A-Za-z0-9_./]+$ ]] \
  || { echo "Unexpected build root in the published binary: $UPSTREAM_ROOT" >&2; exit 1; }
echo "  built in:  $UPSTREAM_ROOT"
echo "  NDK:       $NDK_RELEASE ($NDK_BUILD)"

echo "== Cloning tag v$VERSION"
git -c advice.detachedHead=false clone -q --depth 1 --branch "v$VERSION" "$REPO" "$SRC"
COMMIT="$(git -C "$SRC" rev-parse HEAD)"
echo "  commit $COMMIT"
NDK_DIR="$(ls -d "$ANDROID_HOME"/ndk/*."$NDK_BUILD" 2>/dev/null | head -1 || true)"
[[ -n "$NDK_DIR" ]] || { echo "NDK build $NDK_BUILD is not installed in $ANDROID_HOME/ndk" >&2; exit 2; }
grep -q "'ndk' *: *'${NDK_DIR##*/}'" "$SRC/build.gradle" \
  || { echo "build.gradle at v$VERSION doesn't pin NDK ${NDK_DIR##*/}" >&2; exit 1; }

echo "== Building"
echo "sdk.dir=$ANDROID_HOME" > "$SRC/local.properties"
"$HERE/build-isolated.sh" "$SRC" "$WORK" "$UPSTREAM_ROOT" "$SRC_LOGICAL" "${GRADLE_TASKS[@]}"

echo "== Comparing"
status=0
for entry in "${ARTIFACTS[@]}"; do
  IFS='|' read -r id dir aar <<< "$entry"
  python3 -I "$HERE/compare.py" "$WORK/published/$id-$VERSION.aar" "$SRC/$dir/$aar" "$id" || status=1
done

if [[ $status -ne 0 ]]; then
  echo "== MISMATCH: don't take $VERSION until the differences above are explained" >&2
  exit $status
fi
echo "== OK: Maven Central $VERSION is the v$VERSION source, built with NDK $NDK_RELEASE"

# Every digest is checked before anything is written, and the file is renamed into place complete,
# so a run that fails here leaves the previous pins as they were.
lines=()
for entry in "${ARTIFACTS[@]}"; do
  id="${entry%%|*}"
  digest="$(shasum -a 256 "$WORK/published/$id-$VERSION.aar" | cut -d' ' -f1)"
  [[ "$digest" =~ ^[0-9a-f]{64}$ ]] || { echo "Can't hash $id-$VERSION.aar: '$digest'" >&2; exit 1; }
  lines+=("$id-$VERSION.aar=$digest")
done
PENDING_VERIFICATION_FILE="$(mktemp "$VERIFICATION_FILE.XXXXXX")"
{
  echo "# Written by koom-verify/verify-koom-fast-dump.sh, which rebuilt KOOM $VERSION from source and"
  echo "# found the Maven Central artifacts identical to the rebuild. The build fails when the KOOM"
  echo "# artifacts it resolves aren't listed here. Don't edit this file, run the script."
  echo "version=$VERSION"
  echo "commit=$COMMIT"
  echo "ndk=$NDK_RELEASE ${NDK_DIR##*/}"
  printf '%s\n' "${lines[@]}"
} > "$PENDING_VERIFICATION_FILE"
chmod 644 "$PENDING_VERIFICATION_FILE"
mv "$PENDING_VERIFICATION_FILE" "$VERIFICATION_FILE"
PENDING_VERIFICATION_FILE=""
echo "== Wrote $VERIFICATION_FILE"
