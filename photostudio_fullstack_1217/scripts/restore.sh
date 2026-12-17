#!/bin/bash
set -euo pipefail
if [ "$#" -ne 1 ]; then echo "Usage: $0 /path/to/backup-folder"; exit 2; fi
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="$1"
mkdir -p "$ROOT/instance"
[ -f "$SRC/studio.db" ] && cp "$SRC/studio.db" "$ROOT/instance/studio.db"
[ -d "$SRC/uploads" ] && { rm -rf "$ROOT/instance/uploads"; ditto "$SRC/uploads" "$ROOT/instance/uploads"; }
echo "Restore complete. Stop the app before restoring."
