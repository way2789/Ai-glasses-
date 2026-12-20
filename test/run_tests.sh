#!/usr/bin/env bash
# Host-JVM unit tests for the pure-Java core (no android.* imports).
#
# Convention:
#   src/com/way2789/aiglass/core/*.java   pure-Java logic (MemoryStore, GeminiBridge, BLE UUID/프로토콜 등)
#   test/*Test.java                        plain `public static void main(String[] args)` test classes
#                                          (exit code != 0 / thrown exception = failure)
#
# Usage: bash test/run_tests.sh
set -euo pipefail
cd "$(dirname "$0")/.."

JAVA_HOME="${JAVA_HOME:-/workspace/.local/apkbuild/jdk}"
export PATH="$JAVA_HOME/bin:$PATH"

OUT=test/build/classes
rm -rf "$OUT"
mkdir -p "$OUT"

CORE_SOURCES=$(find src -path '*/core/*.java' 2>/dev/null | sort || true)
if [ -z "$CORE_SOURCES" ]; then
  echo "no pure-Java core sources under src/**/core yet — nothing to test"
  exit 0
fi
TEST_SOURCES=$(find test -maxdepth 1 -name '*Test.java' 2>/dev/null | sort || true)
if [ -z "$TEST_SOURCES" ]; then
  echo "no test/*Test.java files yet"
  exit 0
fi

{
  echo "$CORE_SOURCES"
  echo "$TEST_SOURCES"
} > "$OUT/sources.list"

# test/support: host-JVM shim for Android's built-in org.json (never packaged into the APK)
SUPPORT_SOURCES=$(find test/support -name '*.java' 2>/dev/null | sort || true)
if [ -n "$SUPPORT_SOURCES" ]; then
  echo "$SUPPORT_SOURCES" >> "$OUT/sources.list"
fi

javac -encoding UTF-8 -d "$OUT" @"$OUT/sources.list"

status=0
for t in $TEST_SOURCES; do
  cls=$(basename "$t" .java)
  pkg=$(sed -n 's/^[[:space:]]*package[[:space:]]\+\([^;]*\);.*/\1/p' "$t" | head -1)
  fqcn="$cls"
  if [ -n "${pkg:-}" ]; then fqcn="$pkg.$cls"; fi
  echo "== $fqcn"
  if ! java -cp "$OUT" "$fqcn"; then
    echo "FAILED: $fqcn" >&2
    status=1
  fi
done
exit $status
