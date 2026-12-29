#!/bin/sh
# اختبار التعرف على الصور بلا هاتف
set -e
cd "$(dirname "$0")"; out=$(mktemp -d); s=../android/app/src/main/java/com/qaseda/commander
javac -d "$out" $s/Vision.java $s/Geo.java VisionCheck.java
java -cp "$out" com.qaseda.commander.VisionCheck shots
