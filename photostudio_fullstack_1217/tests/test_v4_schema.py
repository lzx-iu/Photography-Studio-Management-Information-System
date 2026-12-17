from app import create_app, db
from app.models import CustomerAcceptance


def test_v4_customer_acceptance_table_is_created(tmp_path):
    app = create_app({
        'TESTING': True,
        'WTF_CSRF_ENABLED': False,
        'SQLALCHEMY_DATABASE_URI': f"sqlite:///{tmp_path/'v4-test.db'}",
        'UPLOAD_FOLDER': str(tmp_path/'uploads'),
        'SECRET_KEY': 'test-secret-v4',
    })
    with app.app_context():
        assert 'customer_acceptance' in db.metadata.tables
        assert CustomerAcceptance.__table__.c.order_id.unique is True
