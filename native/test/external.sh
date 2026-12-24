#!/usr/bin/env bash
set -eu
export OMP_NUM_THREADS=1 OMP_WAIT_POLICY=PASSIVE
fdpath=$1
shift
exec 9< "$fdpath"
cd "$(dirname "$0")/.."
mkdir -p out/tests
java -XX:-UsePerfData -XX:ActiveProcessorCount=1 -XX:TieredStopAtLevel=1 -m jdk.compiler/com.sun.tools.javac.Main -d out/tests test/NativeMt.java test/ExternalSmoke.java
java -XX:-UsePerfData -XX:ActiveProcessorCount=1 -Xcheck:jni -Djava.library.path=out/linux -cp out/tests app.hibiki.ExternalSmoke /proc/self/fd/9 "$@"
