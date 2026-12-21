#!/usr/bin/env bash
# Local pre-merge gate in one command: fullTest, :app:assembleDebug, :app:lintDebug, :engines:lintDebug.
# Usage: bash tools/full-check.sh [LOG_FILE]   (default: build-full-check.log in the repository root)
# Environment, all required. Each must point at a real file or folder; fullTest checks this first:
#   ZIM_SAMPLE               a local WikiCiv English archive (a file, for the real-archive tests)
#   FIELDKIT_GGUF_FIXTURES   folder with the pinned GGUF chat files (checksums are checked by the tests)
#   FIELDKIT_VISION_FIXTURES folder with the SmolVLM model and visual encoder
#   FIELDKIT_VOICE_FIXTURES  folder with the Whisper Tiny file and the public sample clip jfk.wav
#   FIELDKIT_CPU_DIR         folder with the host bridge library fieldkit_cpu, built from this commit's engines/
#                            (app/build.gradle.kts passes it to the test JVM as java.library.path)
# fullTest also fails when any test is skipped, so a missing fixture cannot pass quietly.
# Stops at the first failing step. Run it on a machine that is not busy: the native and lint steps are long.
set -u
root="$(cd "$(dirname "$0")/.." && pwd)" || exit 9
log="${1:-$root/build-full-check.log}"
cd "$root" || exit 9
./gradlew.bat --offline --console=plain :app:fullTest :app:assembleDebug :app:lintDebug :engines:lintDebug > "$log" 2>&1
rc=$?
echo "full-check exit=$rc  log=$log"
exit "$rc"
