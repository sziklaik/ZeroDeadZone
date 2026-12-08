#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
mkdir -p localbuild/testrun
javac --release 8 -cp localbuild/stubs:localbuild/classes -d localbuild/testrun tests/LayeredPagerRuntimeTest.java
java -cp localbuild/stubs:localbuild/classes:localbuild/testrun LayeredPagerRuntimeTest
