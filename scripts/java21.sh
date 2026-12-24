# shellcheck shell=bash
# Not run by itself. Other scripts include it to find Java 21, which the app is built for.

if [ -x /usr/libexec/java_home ]; then
  # A Mac may answer with a newer version when it has no 21, so the version is checked below.
  JAVA_HOME="$(/usr/libexec/java_home -v 21 2>/dev/null || true)"
fi
java_command="${JAVA_HOME:+$JAVA_HOME/bin/}java"
java_version="$("$java_command" -version 2>&1 | head -n 1 || true)"
case "$java_version" in
  *'"21'*) ;;
  *)
    echo "Java 21 is needed and was not found. Install a Java 21 JDK, then try again." >&2
    exit 1
    ;;
esac
export JAVA_HOME
