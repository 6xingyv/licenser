#!/usr/bin/env sh
set -eu
# Run from the repository root; paths are relative to the calling directory.
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
kotlinc $(find "$ROOT/tools/spdx-importer/src/main/kotlin" -name '*.kt') -jvm-target 17 -d "$TMP/importer.jar"
kotlin -classpath "$TMP/importer.jar" com.mocharealm.licenser.importer.ImportSpdx "$@"
