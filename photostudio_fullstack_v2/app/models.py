from datetime import datetime
from werkzeug.security import generate_password_hash, check_password_hash
from app import db

class Store(db.Model):
    id=db.Column(db.Integer, primary_key=True); name=db.Column(db.String(120), unique=True, nullable=False)
class User(db.Model):
    id=db.Column(db.Integer, primary_key=True); username=db.Column(db.String(80), unique=True, nullable=False)
    display_name=db.Column(db.String(120), nullable=False); password_hash=db.Column(db.String(255), nullable=False)
    role=db.Column(db.String(20), nullable=False); store_id=db.Column(db.Integer, db.ForeignKey('store.id'))
    active=db.Column(db.Boolean, default=True)
    def set_password(self,p): self.password_hash=generate_password_hash(p)
    def check_password(self,p): return check_password_hash(self.password_hash,p)
class Package(db.Model):
    id=db.Column(db.Integer, primary_key=True); store_id=db.Column(db.Integer, db.ForeignKey('store.id'), nullable=False)
    name=db.Column(db.String(120), nullable=False); price=db.Column(db.Integer, nullable=False)
    retouch_quota=db.Column(db.Integer, nullable=False); raw_included=db.Column(db.Boolean, default=False); active=db.Column(db.Boolean, default=True)
class Order(db.Model):
    id=db.Column(db.Integer, primary_key=True); code=db.Column(db.String(40), unique=True, nullable=False)
    store_id=db.Column(db.Integer, db.ForeignKey('store.id'), nullable=False); customer_id=db.Column(db.Integer, db.ForeignKey('user.id'), nullable=False)
    package_id=db.Column(db.Integer, db.ForeignKey('package.id')); package_name=db.Column(db.String(120), nullable=False)
    package_price=db.Column(db.Integer, nullable=False); retouch_quota=db.Column(db.Integer, nullable=False); raw_included=db.Column(db.Boolean, nullable=False)
    appointment_at=db.Column(db.DateTime); stage=db.Column(db.String(40), default='待首款')
    customer_service_id=db.Column(db.Integer, db.ForeignKey('user.id')); photographer_id=db.Column(db.Integer, db.ForeignKey('user.id')); retoucher_id=db.Column(db.Integer, db.ForeignKey('user.id'))
    album_password_hash=db.Column(db.String(255)); album_password_used=db.Column(db.Boolean, default=False)
    selection_locked=db.Column(db.Boolean, default=False); closed=db.Column(db.Boolean, default=False); created_at=db.Column(db.DateTime, default=datetime.utcnow)
class Payment(db.Model):
    id=db.Column(db.Integer, primary_key=True); order_id=db.Column(db.Integer, db.ForeignKey('order.id'), nullable=False)
    sequence=db.Column(db.Integer, nullable=False); amount=db.Column(db.Integer, nullable=False); status=db.Column(db.String(20), default='pending')
    paid_at=db.Column(db.DateTime); confirmed_by=db.Column(db.Integer, db.ForeignKey('user.id')); channel=db.Column(db.String(30), default='offline'); provider_ref=db.Column(db.String(120))
class Photo(db.Model):
    id=db.Column(db.Integer, primary_key=True); order_id=db.Column(db.Integer, db.ForeignKey('order.id'), nullable=False)
    code=db.Column(db.String(60), nullable=False); original_path=db.Column(db.String(500)); sha256=db.Column(db.String(64)); created_at=db.Column(db.DateTime, default=datetime.utcnow); deleted_at=db.Column(db.DateTime)
class PhotoVersion(db.Model):
    id=db.Column(db.Integer, primary_key=True); photo_id=db.Column(db.Integer, db.ForeignKey('photo.id'), nullable=False)
    version_no=db.Column(db.Integer, nullable=False); kind=db.Column(db.String(20), nullable=False); file_path=db.Column(db.String(500), nullable=False)
    sha256=db.Column(db.String(64), nullable=False); uploaded_by=db.Column(db.Integer, db.ForeignKey('user.id')); created_at=db.Column(db.DateTime, default=datetime.utcnow)
    source_version_id=db.Column(db.Integer, db.ForeignKey('photo_version.id'))
class SelectionList(db.Model):
    id=db.Column(db.Integer, primary_key=True); order_id=db.Column(db.Integer, db.ForeignKey('order.id'), nullable=False)
    revision=db.Column(db.Integer, nullable=False); status=db.Column(db.String(20), default='locked'); reason=db.Column(db.Text)
    created_by=db.Column(db.Integer, db.ForeignKey('user.id')); created_at=db.Column(db.DateTime, default=datetime.utcnow)
class SelectionItem(db.Model):
    id=db.Column(db.Integer, primary_key=True); selection_id=db.Column(db.Integer, db.ForeignKey('selection_list.id'), nullable=False); photo_id=db.Column(db.Integer, db.ForeignKey('photo.id'), nullable=False)
class Annotation(db.Model):
    id=db.Column(db.Integer, primary_key=True); order_id=db.Column(db.Integer, db.ForeignKey('order.id'), nullable=False)
    photo_id=db.Column(db.Integer, db.ForeignKey('photo.id'), nullable=False); version_id=db.Column(db.Integer, db.ForeignKey('photo_version.id'), nullable=False)
    kind=db.Column(db.String(20), default='text'); body=db.Column(db.Text, nullable=False); x=db.Column(db.Float); y=db.Column(db.Float); geometry=db.Column(db.Text)
    status=db.Column(db.String(20), default='pending'); created_by=db.Column(db.Integer, db.ForeignKey('user.id')); created_at=db.Column(db.DateTime, default=datetime.utcnow)
class AddonRequest(db.Model):
    id=db.Column(db.Integer, primary_key=True); order_id=db.Column(db.Integer, db.ForeignKey('order.id'), nullable=False)
    requested_count=db.Column(db.Integer, nullable=False); note=db.Column(db.Text); status=db.Column(db.String(20), default='pending')
    confirmed_by=db.Column(db.Integer, db.ForeignKey('user.id')); created_at=db.Column(db.DateTime, default=datetime.utcnow)
class DeliveryBatch(db.Model):
    id=db.Column(db.Integer, primary_key=True); order_id=db.Column(db.Integer, db.ForeignKey('order.id'), nullable=False)
    batch_no=db.Column(db.Integer, nullable=False); status=db.Column(db.String(20), default='confirmed'); confirmed_by=db.Column(db.Integer, db.ForeignKey('user.id')); created_at=db.Column(db.DateTime, default=datetime.utcnow)
class DeliveryItem(db.Model):
    id=db.Column(db.Integer, primary_key=True); batch_id=db.Column(db.Integer, db.ForeignKey('delivery_batch.id'), nullable=False)
    photo_id=db.Column(db.Integer, db.ForeignKey('photo.id'), nullable=False); version_id=db.Column(db.Integer, db.ForeignKey('photo_version.id'), nullable=False)
class ActivityLog(db.Model):
    id=db.Column(db.Integer, primary_key=True); order_id=db.Column(db.Integer, db.ForeignKey('order.id'))
    actor_id=db.Column(db.Integer, db.ForeignKey('user.id'), nullable=False); action=db.Column(db.String(80), nullable=False); detail=db.Column(db.Text)
    created_at=db.Column(db.DateTime, default=datetime.utcnow)
