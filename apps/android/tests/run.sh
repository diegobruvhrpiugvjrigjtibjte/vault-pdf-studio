#!/bin/sh
# The checks of the engine on a computer: no Android needed. JAVA_HOME: a JDK 17 or newer.
cd "$(dirname "$0")/.." || exit 1
O=${OUT:-build/core-tests}; mkdir -p "$O"
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 --release 17 -d "$O" $(find app/src/main/java/com/vaultsemplice/pdfstudio/core -name '*.java') tests/CoreTest.java || exit 1
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -Dstdout.encoding=UTF-8 -cp "$O" CoreTest "$@"
