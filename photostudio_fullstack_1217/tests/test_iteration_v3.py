from datetime import datetime, timedelta
from app import create_app, db
from app.models import User, Order, WorkTask, ActivityLog, Message


def make_app(tmp_path):
    return create_app({
        'TESTING': True,
        'WTF_CSRF_ENABLED': False,
        'SQLALCHEMY_DATABASE_URI': f"sqlite:///{tmp_path/'v3-test.db'}",
        'UPLOAD_FOLDER': str(tmp_path/'uploads'),
        'SECRET_KEY': 'test-secret-v3',
    })


def login(client, username):
    return client.post('/login', data={'username': username, 'password': 'Studio123!'})


def test_audit_log_records_role_and_admin_filter(tmp_path):
    app = make_app(tmp_path)
    client = app.test_client()
    login(client, 'admin')
    client.get('/')
    with app.app_context():
        row = ActivityLog.query.filter_by(actor_username='admin').order_by(ActivityLog.id.desc()).first()
        assert row is not None
        assert row.actor_role == 'admin'
        assert row.result == 'success'
    assert client.get('/admin/logs?role=admin&username=admin').status_code == 200


def test_customer_guide_can_be_completed_and_reopened(tmp_path):
    app = make_app(tmp_path)
    client = app.test_client()
    login(client, 'customer1')
    assert client.post('/guide/done').status_code == 302
    with app.app_context():
        assert User.query.filter_by(username='customer1').first().guide_completed is True
    assert client.post('/guide/reopen').status_code == 302
    with app.app_context():
        assert User.query.filter_by(username='customer1').first().guide_completed is False


def test_staff_task_is_private_to_assignee(tmp_path):
    app = make_app(tmp_path)
    with app.app_context():
        service = User.query.filter_by(username='service').first()
        admin = User.query.filter_by(username='admin').first()
        task = WorkTask(store_id=service.store_id, assigned_to=service.id, created_by=admin.id,
                        title='测试任务', due_at=datetime.utcnow()+timedelta(days=1))
        db.session.add(task); db.session.commit(); tid = task.id
    customer = app.test_client(); login(customer, 'customer1')
    assert customer.post(f'/tasks/{tid}/status', data={'status':'done'}).status_code == 403
    service_client = app.test_client(); login(service_client, 'service')
    assert service_client.post(f'/tasks/{tid}/status', data={'status':'doing'}).status_code == 302


def test_only_customer_service_can_send_customer_message(tmp_path):
    app = make_app(tmp_path)
    with app.app_context():
        customer = User.query.filter_by(username='customer1').first()
        service = User.query.filter_by(username='service').first()
        order = Order(code='LS-TEST-001', store_id=customer.store_id, customer_id=customer.id,
                      package_name='测试套餐', package_price=10000, retouch_quota=2, raw_included=False,
                      customer_service_id=service.id)
        db.session.add(order); db.session.commit(); oid=order.id
    retoucher = app.test_client(); login(retoucher, 'retoucher')
    assert retoucher.post(f'/orders/{oid}/messages', data={'body':'越权测试'}).status_code == 403
    service_client = app.test_client(); login(service_client, 'service')
    assert service_client.post(f'/orders/{oid}/messages', data={'body':'您好，您的样片已发布'}).status_code == 302
    with app.app_context():
        assert Message.query.filter_by(order_id=oid).count() == 1
