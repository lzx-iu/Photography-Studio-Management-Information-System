#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
STAMP="$(date +%Y%m%d_%H%M%S)"
DEST="${1:-$ROOT/backups/$STAMP}"
mkdir -p "$DEST"
[ -f "$ROOT/instance/studio.db" ] && cp "$ROOT/instance/studio.db" "$DEST/studio.db" || true
[ -d "$ROOT/instance/uploads" ] && ditto "$ROOT/instance/uploads" "$DEST/uploads" || true
echo "Backup written to: $DEST"
