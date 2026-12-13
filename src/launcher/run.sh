#!/bin/sh
# Starts Aether Audio on Linux and macOS:   sh run.sh   (or make it executable once: chmod +x run.sh, then ./run.sh)
# Windows users double-click "Run Aether Audio.bat" instead.
cd "$(dirname "$0")" || exit 1

if [ ! -f AetherAudio.jar ]; then
    echo "AetherAudio.jar was not found next to this script. Run build.sh first, or download it from the Releases page."
    exit 1
fi

# Java from PATH, or from the usual install places a double-clicked script does not see
JAVA=java
if ! command -v java >/dev/null 2>&1; then
    for j in /opt/homebrew/opt/openjdk/bin/java /usr/local/opt/openjdk/bin/java "$JAVA_HOME/bin/java"; do
        [ -x "$j" ] && JAVA="$j" && break
    done
fi
if ! command -v "$JAVA" >/dev/null 2>&1 && [ ! -x "$JAVA" ]; then
    echo "Java was not found. Install Java 11 or newer (for example Temurin from https://adoptium.net) and try again."
    exit 1
fi

# "17.0.2" -> 17, "1.8.0_402" -> 8
VERSION=$("$JAVA" -version 2>&1 | sed -n 's/.*version "\([^"]*\)".*/\1/p' | head -n 1)
MAJOR=$(echo "$VERSION" | cut -d. -f1)
[ "$MAJOR" = "1" ] && MAJOR=$(echo "$VERSION" | cut -d. -f2)
if [ -n "$MAJOR" ] && [ "$MAJOR" -lt 11 ] 2>/dev/null; then
    echo "Your Java is version $VERSION, but Aether Audio needs Java 11 or newer."
    exit 1
fi

exec "$JAVA" -jar AetherAudio.jar "$@"
