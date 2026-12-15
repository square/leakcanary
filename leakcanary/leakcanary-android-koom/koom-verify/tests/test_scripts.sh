#!/usr/bin/env bash
# Tests for the shell side of koom-verify that don't need the network, an SDK or a JDK.
set -euo pipefail

HERE="$(cd "$(dirname "$0")/.." && pwd -P)"
T="$(cd "$(mktemp -d "${TMPDIR:-/tmp}/koom-verify-test.XXXXXX")" && pwd -P)"
trap 'rm -rf "$T"' EXIT
failures=0
fail() { echo "FAIL: $*" >&2; failures=$((failures + 1)); }

echo "== A work dir that already has src is refused, and src and the verification file stay as they were"
mkdir -p "$T/occupied/src"
echo keep > "$T/occupied/src/keep"
echo "previous pins" > "$T/occupied.properties"
status=0
# No SDK, so a script that went past the check would stop before downloading anything.
env -u ANDROID_HOME "$HERE/verify-koom-fast-dump.sh" 2.2.3 "$T/occupied.properties" "$T/occupied" 2> "$T/occupied.err" || status=$?
[[ $status -eq 2 ]] || fail "expected exit 2, got $status"
grep -q "src already exists" "$T/occupied.err" || fail "no explanation: $(cat "$T/occupied.err")"
[[ "$(cat "$T/occupied/src/keep" 2>/dev/null)" == keep ]] || fail "the existing src was changed"
[[ "$(cat "$T/occupied.properties")" == "previous pins" ]] || fail "the verification file was changed"

echo "== The build runs with its own Gradle user home and an empty Maven local"
# A stand-in for KOOM's gradlew that records what it was given.
mkdir -p "$T/build/src" "$T/ambient-gradle-home/init.d" "$T/home/.gradle/init.d"
cat > "$T/build/src/gradlew" <<'SH'
#!/usr/bin/env bash
{
  echo "cwd=$PWD"
  echo "GRADLE_USER_HOME=$GRADLE_USER_HOME"
  echo "KOOM_M2=$KOOM_M2"
  echo "KOOM_UPSTREAM_ROOT=$KOOM_UPSTREAM_ROOT"
  echo "KOOM_SRC=$KOOM_SRC"
  echo "KOOM_SRC_LOGICAL=$KOOM_SRC_LOGICAL"
  printf 'arg=%s\n' "$@"
} > "$RECORD"
SH
chmod +x "$T/build/src/gradlew"
RECORD="$T/record" GRADLE_USER_HOME="$T/ambient-gradle-home" HOME="$T/home" \
  "$HERE/build-isolated.sh" "$T/build/src" "$T/build" /upstream/root /logical/src :a:assemble :b:assemble
expect() { grep -qxF -- "$1" "$T/record" || fail "gradlew didn't get '$1'. It got: $(cat "$T/record")"; }
expect "cwd=$T/build/src"
expect "GRADLE_USER_HOME=$T/build/gradle-home"
expect "KOOM_M2=$T/build/m2"
expect "KOOM_UPSTREAM_ROOT=/upstream/root"
expect "KOOM_SRC=$T/build/src"
expect "KOOM_SRC_LOGICAL=/logical/src"
expect "arg=--no-daemon"
expect "arg=-Dmaven.repo.local=$T/build/m2"
expect "arg=--init-script"
expect "arg=$HERE/koom-build.init.gradle"
expect "arg=:a:assemble"
expect "arg=:b:assemble"
[[ -d "$T/build/m2" && -z "$(ls -A "$T/build/m2")" ]] || fail "Maven local isn't an empty directory"
[[ -f "$HERE/koom-build.init.gradle" ]] || fail "the init script is missing"

echo "== A failing build exits non-zero and shows the end of its log"
printf '#!/usr/bin/env bash\necho "the build broke"\nexit 1\n' > "$T/build/src/gradlew"
status=0
"$HERE/build-isolated.sh" "$T/build/src" "$T/build" /upstream/root /logical/src :a:assemble \
  2> "$T/failed.err" || status=$?
[[ $status -eq 1 ]] || fail "expected exit 1, got $status"
grep -q "the build broke" "$T/failed.err" || fail "the build log wasn't shown: $(cat "$T/failed.err")"

if [[ $failures -ne 0 ]]; then
  echo "$failures failure(s)" >&2
  exit 1
fi
echo "All passed"
