#!/bin/sh
# Builds AetherAudio.jar (needs a JDK 11+ on PATH). Everything stays inside this folder.
set -e
cd "$(dirname "$0")"
rm -rf build
mkdir -p build/classes
find src/main/java -name '*.java' > build/sources.txt
javac --release 11 -encoding UTF-8 -Xlint:deprecation -cp lib/flatlaf-3.5.4.jar -d build/classes @build/sources.txt
# the File Explorer file window needs Java 22+; with an older JDK the app uses Java's own windows
javac --release 22 -encoding UTF-8 -d build/classes src/main/java22/aether/*.java || echo "Note: built without the File Explorer file window (needs JDK 22+)."
cp -R src/main/resources/. build/classes/
# bundle FlatLaf into the jar so it is one self-contained file
(cd build/classes && jar xf ../../lib/flatlaf-3.5.4.jar && rm -f META-INF/MANIFEST.MF META-INF/*.SF META-INF/*.RSA META-INF/*.DSA     && mv META-INF/LICENSE META-INF/FlatLaf-LICENSE && cp ../../LICENSE META-INF/LICENSE     && cp ../../THIRD-PARTY-NOTICES.md META-INF/THIRD-PARTY-NOTICES.md)
printf 'Main-Class: aether.Main\nMulti-Release: true\nEnable-Native-Access: ALL-UNNAMED\nAdd-Opens: java.desktop/sun.awt\n' > build/manifest.txt
jar cfm AetherAudio.jar build/manifest.txt -C build/classes .
echo "Built AetherAudio.jar"
