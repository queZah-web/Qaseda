#!/bin/sh
# اختبار التعرف على الصور بلا هاتف
set -e
cd "$(dirname "$0")"; out=$(mktemp -d); s=../android/app/src/main/java/com/qaseda/commander
javac -d "$out" $s/Vision.java $s/Geo.java $s/Cards.java VisionCheck.java CardsCheck.java
java -cp "$out" com.qaseda.commander.VisionCheck shots
java -cp "$out" com.qaseda.commander.CardsCheck
