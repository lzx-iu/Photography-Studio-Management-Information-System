#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
STAMP="$(date +%Y%m%d_%H%M%S)"
DEST="${1:-$ROOT/backups/$STAMP}"
mkdir -p "$DEST"
DB="$ROOT/instance/studio.db"
if [ -f "$DB" ]; then
  python3 - "$DB" "$DEST/studio.db" <<'PY'
import sqlite3, sys
src=sqlite3.connect(sys.argv[1]); dst=sqlite3.connect(sys.argv[2])
src.backup(dst); dst.close(); src.close()
PY
fi
[ -d "$ROOT/instance/uploads" ] && ditto "$ROOT/instance/uploads" "$DEST/uploads" || true
printf 'Backup written to: %s\n' "$DEST"
