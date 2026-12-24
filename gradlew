#!/usr/bin/env sh
# Small verified Gradle bootstrapper for environments without a system Gradle.
set -eu
VERSION=8.9
SHA256=d725d707bfabd4dfdc958c624003b3c80accc03f7037b5122c4b1d0ef15cecab
GRADLE_HOME_BASE="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/mrdz-gradle"
DIST="$GRADLE_HOME_BASE/gradle-$VERSION"
if command -v gradle >/dev/null 2>&1; then
  exec gradle "$@"
fi
if [ ! -x "$DIST/bin/gradle" ]; then
  mkdir -p "$GRADLE_HOME_BASE"
  ZIP="$GRADLE_HOME_BASE/gradle-$VERSION-bin.zip"
  if command -v curl >/dev/null 2>&1; then
    curl -fL --retry 3 "https://services.gradle.org/distributions/gradle-$VERSION-bin.zip" -o "$ZIP"
  elif command -v wget >/dev/null 2>&1; then
    wget -O "$ZIP" "https://services.gradle.org/distributions/gradle-$VERSION-bin.zip"
  else
    echo "Install curl or wget to bootstrap Gradle $VERSION." >&2
    exit 1
  fi
  if command -v sha256sum >/dev/null 2>&1; then
    echo "$SHA256  $ZIP" | sha256sum -c -
  elif command -v shasum >/dev/null 2>&1; then
    echo "$SHA256  $ZIP" | shasum -a 256 -c -
  else
    echo "A SHA-256 utility is required to verify the Gradle download." >&2
    exit 1
  fi
  unzip -q -o "$ZIP" -d "$GRADLE_HOME_BASE"
fi
exec "$DIST/bin/gradle" "$@"
