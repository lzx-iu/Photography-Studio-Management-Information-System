import os
import logging
from flask import Flask
from flask_sqlalchemy import SQLAlchemy
from flask_wtf.csrf import CSRFProtect
from dotenv import load_dotenv
from sqlalchemy import event

db = SQLAlchemy()
csrf = CSRFProtect()

def _sqlite_compat_migrate(engine):
    """Small additive migration for existing V2 SQLite databases; never drops business data."""
    from sqlalchemy import inspect, text
    insp = inspect(engine)
    tables = set(insp.get_table_names())
    additions = {
        'user': [
            ('guide_completed', 'BOOLEAN NOT NULL DEFAULT 0'),
        ],
        'package': [('description', "TEXT NOT NULL DEFAULT ''")],
        'order': [('version_id', 'INTEGER NOT NULL DEFAULT 1'), ('package_description', "TEXT NOT NULL DEFAULT ''"), ('album_password_code', 'VARCHAR(8)'), ('appointment_status', "VARCHAR(24) NOT NULL DEFAULT 'active'"), ('appointment_note', "TEXT NOT NULL DEFAULT ''")],
        'payment': [('version_id', 'INTEGER NOT NULL DEFAULT 1')],
        'activity_log': [
            ('actor_role', "VARCHAR(20) NOT NULL DEFAULT 'unknown'"),
            ('actor_username', "VARCHAR(80) NOT NULL DEFAULT 'unknown'"),
            ('target', 'VARCHAR(180)'), ('result', "VARCHAR(20) NOT NULL DEFAULT 'success'"),
            ('http_status', 'INTEGER'), ('ip_address', 'VARCHAR(64)')
        ]
    }
    with engine.begin() as conn:
        for table, cols in additions.items():
            if table not in tables: continue
            existing = {c['name'] for c in inspect(engine).get_columns(table)}
            for name, ddl in cols:
                if name not in existing:
                    conn.execute(text(f'ALTER TABLE {table} ADD COLUMN {name} {ddl}'))
        # Backfill legacy audit actor fields from the referenced user when possible.
        if 'activity_log' in tables:
            conn.execute(text("UPDATE activity_log SET actor_role=COALESCE((SELECT role FROM user WHERE user.id=activity_log.actor_id),'unknown') WHERE actor_role='unknown'"))
            conn.execute(text("UPDATE activity_log SET actor_username=COALESCE((SELECT username FROM user WHERE user.id=activity_log.actor_id),'unknown') WHERE actor_username='unknown'"))
        # Additive unique indexes also protect databases created by the earlier V2 schema.
        indexes = [
            'CREATE UNIQUE INDEX IF NOT EXISTS uq_payment_order_sequence ON payment(order_id, sequence)',
            'CREATE UNIQUE INDEX IF NOT EXISTS uq_package_store_name ON package(store_id, name)',
            'CREATE UNIQUE INDEX IF NOT EXISTS uq_photo_order_code ON photo(order_id, code)',
            'CREATE UNIQUE INDEX IF NOT EXISTS uq_photo_version_no ON photo_version(photo_id, version_no)',
            'CREATE UNIQUE INDEX IF NOT EXISTS uq_selection_order_revision ON selection_list(order_id, revision)',
            'CREATE UNIQUE INDEX IF NOT EXISTS uq_selection_photo ON selection_item(selection_id, photo_id)',
            'CREATE UNIQUE INDEX IF NOT EXISTS uq_delivery_order_batch ON delivery_batch(order_id, batch_no)',
            'CREATE UNIQUE INDEX IF NOT EXISTS uq_delivery_batch_photo ON delivery_item(batch_id, photo_id)',
        ]
        for stmt in indexes:
            try: conn.execute(text(stmt))
            except Exception as exc: logging.getLogger(__name__).warning('Could not apply integrity index (%s). Check legacy duplicates before release: %s', stmt, exc)

def create_app(test_config=None):
    load_dotenv()
    app = Flask(__name__, instance_relative_config=True)
    os.makedirs(app.instance_path, exist_ok=True)
    app.config.from_mapping(
        SECRET_KEY=os.getenv('SECRET_KEY', 'dev-only-change-this-secret'),
        SQLALCHEMY_DATABASE_URI=os.getenv('DATABASE_URL', 'sqlite:///studio.db'),
        SQLALCHEMY_TRACK_MODIFICATIONS=False,
        UPLOAD_FOLDER=os.path.abspath(os.getenv('UPLOAD_FOLDER', os.path.join(app.instance_path, 'uploads'))),
        MAX_CONTENT_LENGTH=int(os.getenv('MAX_CONTENT_LENGTH', 50 * 1024 * 1024)),
        SESSION_COOKIE_HTTPONLY=True, SESSION_COOKIE_SAMESITE='Lax',
        SESSION_COOKIE_SECURE=os.getenv('SESSION_COOKIE_SECURE', '0') == '1',
    )
    if test_config: app.config.update(test_config)
    if not app.config.get('TESTING') and app.config['SECRET_KEY'] == 'dev-only-change-this-secret':
        app.logger.warning('Using development SECRET_KEY. Set a strong SECRET_KEY in .env before deployment.')
    os.makedirs(app.config['UPLOAD_FOLDER'], exist_ok=True)
    db.init_app(app); csrf.init_app(app)
    from app import models
    from app.routes import bp
    app.register_blueprint(bp)
    with app.app_context():
        # Enforce foreign keys for SQLite connections.
        if app.config['SQLALCHEMY_DATABASE_URI'].startswith('sqlite'):
            @event.listens_for(db.engine, 'connect')
            def _fk_pragma(dbapi_connection, connection_record):
                cur = dbapi_connection.cursor(); cur.execute('PRAGMA foreign_keys=ON'); cur.close()
        db.create_all()
        _sqlite_compat_migrate(db.engine)
        from app.seed import seed_demo
        seed_demo()
    return app
