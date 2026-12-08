import os
from flask import Flask
from flask_sqlalchemy import SQLAlchemy
from flask_wtf.csrf import CSRFProtect
from dotenv import load_dotenv

db = SQLAlchemy()
csrf = CSRFProtect()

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
        SESSION_COOKIE_HTTPONLY=True, SESSION_COOKIE_SAMESITE='Lax', SESSION_COOKIE_SECURE=False,
    )
    if test_config: app.config.update(test_config)
    os.makedirs(app.config['UPLOAD_FOLDER'], exist_ok=True)
    db.init_app(app); csrf.init_app(app)
    from app import models
    from app.routes import bp
    app.register_blueprint(bp)
    with app.app_context():
        db.create_all()
        from app.seed import seed_demo
        seed_demo()
    return app
