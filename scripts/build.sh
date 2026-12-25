#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${HYTALE_SERVER_JAR:?Informe o caminho do HytaleServer.jar}"
version="$(python3 -c 'import json; print(json.load(open("src/main/resources/manifest.json"))["Version"])')"
mkdir -p build/libs
classes="$(mktemp -d)"
trap 'rm -rf "$classes"' EXIT
javac -encoding UTF-8 -cp "$HYTALE_SERVER_JAR" -d "$classes" src/main/java/dev/buildmcp/*.java
artifact="build/libs/mestre-de-obras-$version.jar"
jar --create --file "$artifact" -C "$classes" . -C src/main/resources manifest.json
realpath "$artifact"
