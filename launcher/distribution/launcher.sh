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
case "$VERSION" in
    ""|.*|*..*|*.|*/*|*\\*)
        echo "current.txt has an unsafe version name."
        read -r answer
        exit 1
        ;;
esac
printf '%s' "$VERSION" | grep -Eq '^[A-Za-z0-9._-]+$' || {
    echo "current.txt has an unsafe version name."
    read -r answer
    exit 1
}
recover() {
    [ -d "$ROOT/versions/$VERSION/lib" ] && return 0
    marked=0
    unmarked=0
    prev=""
    unmarked_prev=""
    for dir in "$ROOT/versions"/.update-*; do
        [ -d "$dir/previous/lib" ] || continue
        mark=""
        [ -f "$dir/previous/recover.version" ] && mark=$(head -n 1 "$dir/previous/recover.version")
        if [ "$mark" = "$VERSION" ]; then
            marked=$((marked + 1))
            prev="$dir/previous"
        elif [ -z "$mark" ]; then
            unmarked=$((unmarked + 1))
            unmarked_prev="$dir/previous"
        fi
    done
    [ "$marked" -gt 1 ] && return 0
    if [ "$marked" -eq 0 ]; then
        [ "$unmarked" -eq 1 ] || return 0
        prev="$unmarked_prev"
    fi
    [ -n "$prev" ] || return 0
    [ -d "$ROOT/versions/$VERSION/lib" ] && return 0
    if [ -e "$ROOT/versions/$VERSION" ]; then
        rm -rf "$ROOT/versions/$VERSION"
        [ -e "$ROOT/versions/$VERSION" ] && return 0
    fi
    mv "$prev" "$ROOT/versions/$VERSION"
}
if [ ! -d "$ROOT/versions/$VERSION/lib" ]; then
    recover
fi
if [ "$LAUNCHER_RECOVER_ONLY" = "1" ]; then
    exit 0
fi
JAVA="$JAVA_HOME/bin/java"
[ -x "$JAVA" ] || JAVA=java
exec "$JAVA" -cp "$ROOT/versions/$VERSION/lib/*" game.launcher.LauncherKt "$ROOT" "$@"
