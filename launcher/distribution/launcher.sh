#!/bin/sh
# Stable launcher entry. It is unpacked once and never updated: it reads current.txt
# and starts the launcher from versions/<version>/lib. Needs Java 21 or newer.
ROOT="$(cd "$(dirname "$0")" && pwd)"
if [ ! -f "$ROOT/current.txt" ]; then
    echo "current.txt is missing next to launcher.sh. Unpack the whole game archive."
    read -r answer
    exit 1
fi
VERSION=$(head -n 1 "$ROOT/current.txt")
JAVA="$JAVA_HOME/bin/java"
[ -x "$JAVA" ] || JAVA=java
exec "$JAVA" -cp "$ROOT/versions/$VERSION/lib/*" game.launcher.LauncherKt "$ROOT" "$@"
