#!/usr/bin/env python3
"""Read-only checks for a local SQLite studio.db; reports duplicates and FK violations."""
import os, sqlite3
DB = os.environ.get('STUDIO_DB', os.path.join('instance', 'studio.db'))
if not os.path.exists(DB):
    raise SystemExit(f'数据库不存在：{DB}。请先在项目根目录启动一次系统。')
con = sqlite3.connect(DB)
con.row_factory = sqlite3.Row
checks = {
    'payment(order_id, sequence)': "SELECT order_id, sequence, COUNT(*) n FROM payment GROUP BY order_id, sequence HAVING n>1",
    'package(store_id, name)': "SELECT store_id, name, COUNT(*) n FROM package GROUP BY store_id, name HAVING n>1",
    'photo(order_id, code)': "SELECT order_id, code, COUNT(*) n FROM photo GROUP BY order_id, code HAVING n>1",
    'photo_version(photo_id, version_no)': "SELECT photo_id, version_no, COUNT(*) n FROM photo_version GROUP BY photo_id, version_no HAVING n>1",
    'selection_list(order_id, revision)': "SELECT order_id, revision, COUNT(*) n FROM selection_list GROUP BY order_id, revision HAVING n>1",
    'selection_item(selection_id, photo_id)': "SELECT selection_id, photo_id, COUNT(*) n FROM selection_item GROUP BY selection_id, photo_id HAVING n>1",
    'delivery_batch(order_id, batch_no)': "SELECT order_id, batch_no, COUNT(*) n FROM delivery_batch GROUP BY order_id, batch_no HAVING n>1",
    'delivery_item(batch_id, photo_id)': "SELECT batch_id, photo_id, COUNT(*) n FROM delivery_item GROUP BY batch_id, photo_id HAVING n>1",
}
problems = 0
for label, sql in checks.items():
    rows = con.execute(sql).fetchall()
    if rows:
        problems += len(rows); print(f'[重复数据] {label}:')
        for row in rows: print('  ', dict(row))
    else: print(f'[通过] {label}')
violations = con.execute('PRAGMA foreign_key_check').fetchall()
if violations:
    problems += len(violations); print('[外键异常]')
    for row in violations: print('  ', tuple(row))
else: print('[通过] PRAGMA foreign_key_check')
con.close()
if problems:
    raise SystemExit(f'发现 {problems} 项完整性问题。请备份数据库后人工核对，不要直接删除业务数据。')
print('完整性检查通过。')
