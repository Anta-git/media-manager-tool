#!/bin/sh
# Fills the demo while the image is built, so a visitor only waits for the app to start.
set -e
java -jar /app/app.jar &
app=$!
api=http://127.0.0.1:8080/api
for i in $(seq 120); do
  # Duplicates are searched last
  if curl -sf "$api/jobs" | grep -q '"type":"duplicates"[^}]*"state":"done"'; then ready=1; break; fi
  sleep 1
done
[ "$ready" ] || { echo "The demo was not ready in time"; exit 1; }
count=$(curl -sf "$api/stats" | sed 's/.*"photos":\([0-9]*\).*/\1/')
for id in $(seq "$count"); do
  curl -sf -o /dev/null "$api/photos/$id/thumbnail"
done
kill "$app"
wait "$app" || true # Java reports being stopped as an error
