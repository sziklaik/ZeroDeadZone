#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
rm -f /mnt/data/zdz4/external-files/ZeroDeadZone-trace.txt
mkdir -p localbuild/tests
javac --release 8 -g:none -cp localbuild/classes:localbuild/stubs -d localbuild/tests tests/TxtTraceRuntimeTest.java
java -cp localbuild/tests:localbuild/classes:localbuild/stubs TxtTraceRuntimeTest
