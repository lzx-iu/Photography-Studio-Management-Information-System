from app import create_app, db
from app.models import User, Package, Order, Payment

def test_demo_seed_and_login(tmp_path):
    app=create_app({'TESTING':True,'WTF_CSRF_ENABLED':False,'SQLALCHEMY_DATABASE_URI':f"sqlite:///{tmp_path/'test.db'}",'UPLOAD_FOLDER':str(tmp_path/'uploads'),'SECRET_KEY':'test-secret'})
    with app.app_context():
        assert User.query.count() >= 6
        assert Package.query.count() >= 2
        assert User.query.filter_by(username='admin').first().check_password('Studio123!')
    c=app.test_client()
    r=c.post('/login',data={'username':'admin','password':'Studio123!'})
    assert r.status_code==302
    assert c.get('/').status_code==200
