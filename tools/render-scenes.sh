#!/bin/bash
# Render the bundled artwork once when the original illustration changes.
set -eu
cd "$(dirname "$0")"
work=$(mktemp -d)
chrome=${CHROME:-"/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"}
{
  echo '<!doctype html><canvas width="1080" height="660"></canvas><canvas width="1080" height="660"></canvas><script>'
  cat scenes.js
  echo "document.querySelectorAll('canvas').forEach(c=>c.textContent=c.toDataURL('image/webp',0.93));</script>"
} > "$work/render.html"
"$chrome" --no-first-run --disable-background-networking --headless --disable-gpu --user-data-dir="$work/profile" --dump-dom "file://$work/render.html" > "$work/dom"
python3 - "$work/dom" <<'PY'
import base64, re, sys, pathlib
images=re.findall('data:image/webp;base64,([A-Za-z0-9+/=]+)',open(sys.argv[1]).read())
assert len(images)==2
for name,data in zip(['lord','rezka'],images):
    pathlib.Path('../app/src/main/assets/'+name+'.webp').write_bytes(base64.b64decode(data))
PY
