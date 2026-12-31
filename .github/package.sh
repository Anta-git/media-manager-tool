#!/usr/bin/env bash
# Builds the download for the system it runs on, with its own Java and PostgreSQL, and checks that it can scan pictures.
# Writes target/download. Linux also writes the jar that runs anywhere with Java 21.
set -euo pipefail
cd "$(dirname "$0")/.."

name=media-manager
out=target/download
postgres=io.zonky.test.postgres:embedded-postgres-binaries
rm -rf "$out" target/package
mkdir -p "$out" target/package

build() { mvn -B -q -DskipTests package "$@"; }
if [ "${RUNNER_OS:-Linux}" = Windows ]; then
  # Without a console there would be no window to close, and so no way to stop the app
  options=(--win-console)
  launcher=$name/$name.exe
  others=(linux-amd64 darwin-amd64 darwin-arm64v8)
else
  options=()
  launcher=$name/bin/$name
  others=(windows-amd64 darwin-amd64 darwin-arm64v8)
  build
  cp target/media-manager-tool-*.jar "$out/$name.jar"
fi

# Leaves out the other systems' PostgreSQL, which is most of the size
excludes=$(printf ",$postgres-%s" "${others[@]}")
build -Dspring-boot.excludes="${excludes:1}"
mkdir target/package/input
cp target/media-manager-tool-*.jar target/package/input/app.jar
jpackage --type app-image --name "$name" --input target/package/input --main-jar app.jar --dest target/package \
  --jlink-options "--strip-debug --no-man-pages --no-header-files --compress zip-6" "${options[@]}"
if [ "${RUNNER_OS:-Linux}" = Windows ]; then
  sed 's/\r\?$/\r/' package/README.txt > "target/package/$name/README.txt"
else
  cp package/README.txt "target/package/$name/"
fi

# Not on the PATH of a normal computer, so make sure the app does not need it
unset JAVA_HOME JAVA_TOOL_OPTIONS
"target/package/$launcher" --server.port=8098 --photos.open-browser=false --photos.data-dir="$PWD/target/package/data" \
  > target/package/log.txt 2>&1 &
app=$!
api=http://localhost:8098/api
pictures=$PWD/demo/pictures
if [ "${RUNNER_OS:-Linux}" = Windows ]; then pictures=$(cygpath -m "$pictures"); fi
fetch() { curl -sf --noproxy localhost -H 'X-Media-Manager: 1' -H 'Content-Type: application/json' "$@"; }
try() { for _ in $(seq 90); do if "$@"; then return; fi; sleep 1; done; return 1; }
scanned() { fetch "$api/jobs" | grep -q '"state":"done"'; }
works() {
  try fetch -o target/package/stats.json "$api/stats" &&
    fetch -o target/package/job.json -d "{\"path\":\"$pictures\"}" "$api/scans" &&
    try scanned &&
    fetch -o target/package/thumbnail.jpg "$api/photos/1/thumbnail"
}
if works; then ok=1; fi
kill "$app" || true
if [ -z "${ok:-}" ]; then
  cat target/package/log.txt
  echo "The packaged app does not work"
  exit 1
fi

if [ "${RUNNER_OS:-Linux}" = Windows ]; then
  (cd target/package && 7z a -bso0 "../download/$name-windows.zip" "$name")
else
  tar -C target/package -czf "$out/$name-linux.tar.gz" "$name"
fi
ls -lh "$out"
