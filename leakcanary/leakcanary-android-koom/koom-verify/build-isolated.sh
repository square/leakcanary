#!/usr/bin/env bash
# Runs a KOOM checkout's own Gradle build with nothing from this machine's Gradle setup in it.
#
#   build-isolated.sh <src-dir> <work-dir> <upstream-root> <src-logical> <gradle-task>...
#
# The build gets a fresh Gradle user home under <work-dir> (no init scripts, gradle.properties or
# caches from ~/.gradle or $GRADLE_USER_HOME) and an empty Maven local repository. KOOM's build
# resolves from mavenLocal() before Maven Central, and koom-build.init.gradle stops the build if any
# project still sees another Maven local. It also maps <src-dir> and <src-logical> to <upstream-root>
# in the native compiler flags. Called by verify-koom-fast-dump.sh.
set -euo pipefail

USAGE="usage: $0 <src-dir> <work-dir> <upstream-root> <src-logical> <gradle-task>..."
SRC="${1:?$USAGE}"
WORK="${2:?$USAGE}"
UPSTREAM_ROOT="${3:?$USAGE}"
SRC_LOGICAL="${4:?$USAGE}"
shift 4
[[ $# -gt 0 ]] || { echo "$USAGE" >&2; exit 2; }
HERE="$(cd "$(dirname "$0")" && pwd -P)"

mkdir -p "$WORK/gradle-home" "$WORK/m2"
(cd "$SRC" && GRADLE_USER_HOME="$WORK/gradle-home" KOOM_M2="$WORK/m2" \
  KOOM_UPSTREAM_ROOT="$UPSTREAM_ROOT" KOOM_SRC="$SRC" KOOM_SRC_LOGICAL="$SRC_LOGICAL" \
  ./gradlew --no-daemon -q -Dmaven.repo.local="$WORK/m2" \
  --init-script "$HERE/koom-build.init.gradle" "$@") \
  > "$WORK/build.log" 2>&1 || { tail -30 "$WORK/build.log" >&2; exit 1; }
