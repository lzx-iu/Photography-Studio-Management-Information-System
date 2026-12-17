from app import db
from app.models import Store,User,Package

def seed_demo():
    if Store.query.first(): return
    s=Store(name='总店'); db.session.add(s); db.session.flush()
    accounts=[('admin','管理员','admin'),('service','客服','service'),('retoucher','修图师','retoucher'),('photographer','摄影师','photographer'),('customer1','客户一','customer'),('customer2','客户二','customer')]
    for username,name,role in accounts:
        u=User(username=username,display_name=name,role=role,store_id=s.id); u.set_password('Studio123!'); db.session.add(u)
    db.session.add_all([Package(store_id=s.id,name='典藏写真',price=298000,retouch_quota=12,raw_included=True),Package(store_id=s.id,name='轻享写真',price=158000,retouch_quota=8,raw_included=False)])
    db.session.commit()
