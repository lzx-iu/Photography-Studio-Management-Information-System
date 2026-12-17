from datetime import datetime
from sqlalchemy import CheckConstraint, UniqueConstraint, Index
from werkzeug.security import generate_password_hash, check_password_hash
from app import db

class Store(db.Model):
    id = db.Column(db.Integer, primary_key=True)
    name = db.Column(db.String(120), unique=True, nullable=False)

class User(db.Model):
    id = db.Column(db.Integer, primary_key=True)
    username = db.Column(db.String(80), unique=True, nullable=False)
    display_name = db.Column(db.String(120), nullable=False)
    password_hash = db.Column(db.String(255), nullable=False)
    role = db.Column(db.String(20), nullable=False)
    store_id = db.Column(db.Integer, db.ForeignKey('store.id'), nullable=False, index=True)
    active = db.Column(db.Boolean, default=True, nullable=False)
    guide_completed = db.Column(db.Boolean, default=False, nullable=False)
    def set_password(self, password): self.password_hash = generate_password_hash(password)
    def check_password(self, password): return check_password_hash(self.password_hash, password)

class Package(db.Model):
    id = db.Column(db.Integer, primary_key=True)
    store_id = db.Column(db.Integer, db.ForeignKey('store.id'), nullable=False, index=True)
    name = db.Column(db.String(120), nullable=False)
    price = db.Column(db.Integer, nullable=False)
    retouch_quota = db.Column(db.Integer, nullable=False)
    raw_included = db.Column(db.Boolean, default=False, nullable=False)
    description = db.Column(db.Text, default='', nullable=False)
    active = db.Column(db.Boolean, default=True, nullable=False)
    __table_args__ = (CheckConstraint('price >= 0'), CheckConstraint('retouch_quota >= 0'), UniqueConstraint('store_id','name', name='uq_package_store_name'))

class Order(db.Model):
    id = db.Column(db.Integer, primary_key=True)
    code = db.Column(db.String(40), unique=True, nullable=False)
    store_id = db.Column(db.Integer, db.ForeignKey('store.id'), nullable=False, index=True)
    customer_id = db.Column(db.Integer, db.ForeignKey('user.id'), nullable=False, index=True)
    package_id = db.Column(db.Integer, db.ForeignKey('package.id'))
    package_name = db.Column(db.String(120), nullable=False)
    package_price = db.Column(db.Integer, nullable=False)
    retouch_quota = db.Column(db.Integer, nullable=False)
    raw_included = db.Column(db.Boolean, nullable=False)
    package_description = db.Column(db.Text, default='', nullable=False)
    appointment_status = db.Column(db.String(24), default='active', nullable=False)
    appointment_note = db.Column(db.Text, default='', nullable=False)
    appointment_at = db.Column(db.DateTime, index=True)
    stage = db.Column(db.String(40), default='待首款', nullable=False, index=True)
    customer_service_id = db.Column(db.Integer, db.ForeignKey('user.id'), index=True)
    photographer_id = db.Column(db.Integer, db.ForeignKey('user.id'), index=True)
    retoucher_id = db.Column(db.Integer, db.ForeignKey('user.id'), index=True)
    album_password_hash = db.Column(db.String(255))
    album_password_code = db.Column(db.String(8))  # 明文仅供管理员告知客户，不向摄影师展示
    album_password_used = db.Column(db.Boolean, default=False, nullable=False)
    selection_locked = db.Column(db.Boolean, default=False, nullable=False)
    closed = db.Column(db.Boolean, default=False, nullable=False, index=True)
    created_at = db.Column(db.DateTime, default=datetime.utcnow, nullable=False)
    version_id = db.Column(db.Integer, default=1, nullable=False)
    __mapper_args__ = {'version_id_col': version_id}

class Payment(db.Model):
    id = db.Column(db.Integer, primary_key=True)
    order_id = db.Column(db.Integer, db.ForeignKey('order.id'), nullable=False, index=True)
    sequence = db.Column(db.Integer, nullable=False)
    amount = db.Column(db.Integer, nullable=False, default=0)
    status = db.Column(db.String(20), default='pending', nullable=False)
    paid_at = db.Column(db.DateTime)
    confirmed_by = db.Column(db.Integer, db.ForeignKey('user.id'))
    channel = db.Column(db.String(30), default='offline')
    provider_ref = db.Column(db.String(120))
    version_id = db.Column(db.Integer, default=1, nullable=False)
    __mapper_args__ = {'version_id_col': version_id}
    __table_args__ = (UniqueConstraint('order_id','sequence',name='uq_payment_order_sequence'), CheckConstraint('sequence BETWEEN 1 AND 3'), CheckConstraint('amount >= 0'))

class Photo(db.Model):
    id = db.Column(db.Integer, primary_key=True)
    order_id = db.Column(db.Integer, db.ForeignKey('order.id'), nullable=False, index=True)
    code = db.Column(db.String(60), nullable=False)
    original_path = db.Column(db.String(500))
    sha256 = db.Column(db.String(64))
    created_at = db.Column(db.DateTime, default=datetime.utcnow, nullable=False)
    deleted_at = db.Column(db.DateTime)
    __table_args__ = (UniqueConstraint('order_id','code',name='uq_photo_order_code'),)

class PhotoVersion(db.Model):
    id = db.Column(db.Integer, primary_key=True)
    photo_id = db.Column(db.Integer, db.ForeignKey('photo.id'), nullable=False, index=True)
    version_no = db.Column(db.Integer, nullable=False)
    kind = db.Column(db.String(20), nullable=False)
    file_path = db.Column(db.String(500), nullable=False)
    sha256 = db.Column(db.String(64), nullable=False)
    uploaded_by = db.Column(db.Integer, db.ForeignKey('user.id'))
    created_at = db.Column(db.DateTime, default=datetime.utcnow, nullable=False)
    source_version_id = db.Column(db.Integer, db.ForeignKey('photo_version.id'))
    __table_args__ = (UniqueConstraint('photo_id','version_no',name='uq_photo_version_no'), CheckConstraint('version_no > 0'))

class SelectionList(db.Model):
    id = db.Column(db.Integer, primary_key=True)
    order_id = db.Column(db.Integer, db.ForeignKey('order.id'), nullable=False, index=True)
    revision = db.Column(db.Integer, nullable=False)
    status = db.Column(db.String(20), default='locked', nullable=False)
    reason = db.Column(db.Text)
    created_by = db.Column(db.Integer, db.ForeignKey('user.id'))
    created_at = db.Column(db.DateTime, default=datetime.utcnow, nullable=False)
    __table_args__ = (UniqueConstraint('order_id','revision',name='uq_selection_order_revision'),)

class SelectionItem(db.Model):
    id = db.Column(db.Integer, primary_key=True)
    selection_id = db.Column(db.Integer, db.ForeignKey('selection_list.id'), nullable=False, index=True)
    photo_id = db.Column(db.Integer, db.ForeignKey('photo.id'), nullable=False)
    __table_args__ = (UniqueConstraint('selection_id','photo_id',name='uq_selection_photo'),)

class Annotation(db.Model):
    id = db.Column(db.Integer, primary_key=True)
    order_id = db.Column(db.Integer, db.ForeignKey('order.id'), nullable=False, index=True)
    photo_id = db.Column(db.Integer, db.ForeignKey('photo.id'), nullable=False)
    version_id = db.Column(db.Integer, db.ForeignKey('photo_version.id'), nullable=False)
    kind = db.Column(db.String(20), default='text', nullable=False)
    body = db.Column(db.Text, nullable=False)
    x = db.Column(db.Float); y = db.Column(db.Float); geometry = db.Column(db.Text)
    status = db.Column(db.String(20), default='pending', nullable=False)
    created_by = db.Column(db.Integer, db.ForeignKey('user.id'))
    created_at = db.Column(db.DateTime, default=datetime.utcnow, nullable=False)

class AddonRequest(db.Model):
    id = db.Column(db.Integer, primary_key=True)
    order_id = db.Column(db.Integer, db.ForeignKey('order.id'), nullable=False, index=True)
    requested_count = db.Column(db.Integer, nullable=False)
    note = db.Column(db.Text)
    status = db.Column(db.String(20), default='pending', nullable=False)
    confirmed_by = db.Column(db.Integer, db.ForeignKey('user.id'))
    created_at = db.Column(db.DateTime, default=datetime.utcnow, nullable=False)
    __table_args__ = (CheckConstraint('requested_count > 0'),)

class DeliveryBatch(db.Model):
    id = db.Column(db.Integer, primary_key=True)
    order_id = db.Column(db.Integer, db.ForeignKey('order.id'), nullable=False, index=True)
    batch_no = db.Column(db.Integer, nullable=False)
    status = db.Column(db.String(20), default='confirmed', nullable=False)
    confirmed_by = db.Column(db.Integer, db.ForeignKey('user.id'))
    created_at = db.Column(db.DateTime, default=datetime.utcnow, nullable=False)
    __table_args__ = (UniqueConstraint('order_id','batch_no',name='uq_delivery_order_batch'),)

class DeliveryItem(db.Model):
    id = db.Column(db.Integer, primary_key=True)
    batch_id = db.Column(db.Integer, db.ForeignKey('delivery_batch.id'), nullable=False, index=True)
    photo_id = db.Column(db.Integer, db.ForeignKey('photo.id'), nullable=False)
    version_id = db.Column(db.Integer, db.ForeignKey('photo_version.id'), nullable=False)
    __table_args__ = (UniqueConstraint('batch_id','photo_id',name='uq_delivery_batch_photo'),)

class ActivityLog(db.Model):
    id = db.Column(db.Integer, primary_key=True)
    order_id = db.Column(db.Integer, db.ForeignKey('order.id'), index=True)
    actor_id = db.Column(db.Integer, db.ForeignKey('user.id'), nullable=False, index=True)
    actor_role = db.Column(db.String(20), nullable=False)
    actor_username = db.Column(db.String(80), nullable=False)
    action = db.Column(db.String(80), nullable=False, index=True)
    target = db.Column(db.String(180))
    detail = db.Column(db.Text)
    result = db.Column(db.String(20), default='success', nullable=False)
    http_status = db.Column(db.Integer)
    ip_address = db.Column(db.String(64))
    created_at = db.Column(db.DateTime, default=datetime.utcnow, nullable=False, index=True)

class WorkTask(db.Model):
    id = db.Column(db.Integer, primary_key=True)
    store_id = db.Column(db.Integer, db.ForeignKey('store.id'), nullable=False, index=True)
    order_id = db.Column(db.Integer, db.ForeignKey('order.id'), index=True)
    assigned_to = db.Column(db.Integer, db.ForeignKey('user.id'), nullable=False, index=True)
    created_by = db.Column(db.Integer, db.ForeignKey('user.id'), nullable=False)
    title = db.Column(db.String(160), nullable=False)
    description = db.Column(db.Text)
    due_at = db.Column(db.DateTime, index=True)
    status = db.Column(db.String(20), default='todo', nullable=False, index=True)
    created_at = db.Column(db.DateTime, default=datetime.utcnow, nullable=False)

class Message(db.Model):
    id = db.Column(db.Integer, primary_key=True)
    order_id = db.Column(db.Integer, db.ForeignKey('order.id'), nullable=False, index=True)
    sender_id = db.Column(db.Integer, db.ForeignKey('user.id'), nullable=False)
    recipient_id = db.Column(db.Integer, db.ForeignKey('user.id'), nullable=False)
    body = db.Column(db.Text, nullable=False)
    created_at = db.Column(db.DateTime, default=datetime.utcnow, nullable=False)
    read_at = db.Column(db.DateTime)

Index('ix_log_filter', ActivityLog.actor_role, ActivityLog.actor_username, ActivityLog.action, ActivityLog.created_at)


class RevisionRequest(db.Model):
    id = db.Column(db.Integer, primary_key=True)
    order_id = db.Column(db.Integer, db.ForeignKey('order.id'), nullable=False, index=True)
    photo_id = db.Column(db.Integer, db.ForeignKey('photo.id'), nullable=False)
    version_id = db.Column(db.Integer, db.ForeignKey('photo_version.id'), nullable=False)
    customer_id = db.Column(db.Integer, db.ForeignKey('user.id'), nullable=False)
    body = db.Column(db.Text, nullable=False)
    status = db.Column(db.String(20), default='pending', nullable=False)
    created_at = db.Column(db.DateTime, default=datetime.utcnow, nullable=False)
    updated_at = db.Column(db.DateTime, default=datetime.utcnow, onupdate=datetime.utcnow, nullable=False)


class CustomerAcceptance(db.Model):
    """Latest customer acceptance state; independent from payment state."""
    id = db.Column(db.Integer, primary_key=True)
    order_id = db.Column(db.Integer, db.ForeignKey('order.id'), nullable=False, unique=True, index=True)
    status = db.Column(db.String(20), default='pending', nullable=False)
    accepted_by = db.Column(db.Integer, db.ForeignKey('user.id'))
    accepted_at = db.Column(db.DateTime)
    updated_at = db.Column(db.DateTime, default=datetime.utcnow, onupdate=datetime.utcnow, nullable=False)
