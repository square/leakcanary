# koom-verify

[KOOM](https://github.com/KwaiAppTeam/KOOM)'s fast dump writes heap dumps from a forked process, using
native code that calls private ART functions. `leakcanary-android-koom` ships it, and
`leakcanary-android-core` depends on it, so that native code runs in the process of every app with
LeakCanary that doesn't exclude it, and the binaries on Maven Central have to be the source that was
reviewed.

`verify-koom-fast-dump.sh` checks that. It rebuilds a KOOM version from its git tag with the NDK the
published binaries were built with, then compares every file in the Maven Central AARs with the
rebuild: `koom-fast-dump`, `kwai-android-base` and `koom-monitor-base`, shared and `-static`. Every
file has to be byte-identical, except the GNU build ID of the native libraries. The script's header
explains why that one can't be reproduced.

```bash
leakcanary/leakcanary-android-koom/koom-verify/verify-koom-fast-dump.sh <version> \
  leakcanary/leakcanary-android-koom/koom-verification.properties [work-dir]
```

It needs git, curl, python3, JDK 11 (found with `/usr/libexec/java_home`, or set `KOOM_JAVA_HOME`),
`ANDROID_HOME`, and the NDK the published binaries name, installed in the SDK. KOOM's Gradle build
installs CMake 3.18.1 into the SDK if it isn't there. A run takes a few minutes.

Run it on macOS. KOOM's binaries were published from a Mac, and every native library has a
`.comment` section naming the compilers that built its objects. The NDK's macOS clang is built
without BOLT and MLGO and names itself `-bolt, -mlgo`, while the runtime objects the NDK ships were
built on Linux and say `+bolt, +mlgo`. A macOS link records both strings, and a Linux link records
the one they share. Rebuilt on Linux, KOOM 2.2.3 matches Maven Central in every other section of
every native library, code, data, symbols and relocations included, and the script still fails.

When everything matches, it writes the verification file: the version, the tag's commit, the NDK, and
the SHA-256 of each AAR. The file is renamed into place complete, so when something differs, or the
run fails for any other reason, the previous file is left as it was.

The work dir defaults to a temporary directory that's deleted afterwards. A work dir passed in must
not already have a `src` directory: the script clones into it and refuses to touch one that's there.

The script is split into pieces that each do one thing:

| File | What it does |
| --- | --- |
| `verify-koom-fast-dump.sh` | Downloads, clones, runs the others and writes the verification file. |
| `facts.py` | Reads the publisher's source root and NDK build from the published native library. |
| `build-isolated.sh` | Runs KOOM's Gradle build with its own Gradle user home and an empty Maven local. |
| `koom-build.init.gradle` | Maps the checkout path to the publisher's, and stops the build if a project sees another Maven local. |
| `compare.py` | Compares one published AAR with its rebuild. |

## How the build uses it

`koom-verification.properties`, next to the module's `build.gradle.kts`, is committed. Two Gradle tasks
read it:

* `verifyKoomArtifacts` runs before every build of the module. It hashes the KOOM AARs the module
  resolves and fails unless each one is listed with the same SHA-256. Bumping the KOOM version without
  running the script then fails the build, and so does an artifact that changed after it was verified.
  It only hashes files, so it needs none of what the script needs.
* `verifyKoomSource` runs the script and fails unless the verification file it writes is the committed
  one. It's too slow and needs too much installed to be part of `build`.
  [`koom-verify.yml`](../../../.github/workflows/koom-verify.yml) runs it on a macOS runner, for every
  pull request and before the snapshot and release publishing jobs, which need it to pass.

A KOOM bump never needs a change to the script: the version is an argument, and the NDK is read from
the published binaries. The script only changes when a KOOM release changes how KOOM is built, for
example a Gradle version that needs another JDK or renamed build outputs, and those fail loudly. A
bump that changes the NDK also needs the NDK installed by `koom-verify.yml` changed.

## Tests

```bash
cd leakcanary/leakcanary-android-koom/koom-verify
python3 -I -m unittest discover -s tests
tests/test_scripts.sh
```

They cover what can be checked without the network, an SDK or a JDK, and the `koom-verify` CI job runs
them before the rebuild: the archive comparison, on AARs built in memory, including repeated entry
names and directory entries that carry data; the Gradle isolation, with a stand-in for KOOM's
`gradlew`; and a work dir that already has `src`.
