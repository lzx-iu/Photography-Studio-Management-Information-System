import os, uuid, hashlib, json, secrets, string, io, zipfile
from datetime import datetime, timedelta
from functools import wraps
from flask import Blueprint, render_template, request, redirect, url_for, session, flash, abort, current_app, send_file, jsonify
from werkzeug.utils import secure_filename
from werkzeug.security import generate_password_hash, check_password_hash
from app import db
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm.exc import StaleDataError
from app.models import User,Store,Package,Order,Payment,Photo,PhotoVersion,SelectionList,SelectionItem,Annotation,AddonRequest,DeliveryBatch,DeliveryItem,ActivityLog,WorkTask,Message,RevisionRequest,CustomerAcceptance

bp=Blueprint('main',__name__)
ROLES={'customer':'客户','service':'客服','admin':'管理员','retoucher':'修图师','photographer':'摄影师'}
ALLOWED={'jpg','jpeg','png','webp','tif','tiff','raw','dng','cr2','nef','arw'}

def me():
    u=db.session.get(User,session.get('uid')) if session.get('uid') else None
    return u if u and u.active else None
def login_required(f):
    @wraps(f)
    def w(*a,**k):
        if not me(): return redirect(url_for('main.login'))
        return f(*a,**k)
    return w
def roles(*r):
    def deco(f):
        @wraps(f)
        def w(*a,**k):
            u=me()
            if not u: return redirect(url_for('main.login'))
            if u.role not in r: abort(403)
            return f(*a,**k)
        return w
    return deco
def log(action,order=None,detail='',target=None,result='success'):
    u=me()
    if not u: return
    db.session.add(ActivityLog(order_id=order.id if order else None,actor_id=u.id,actor_role=u.role,actor_username=u.username,action=action,target=target or (order.code if order else None),detail=detail,result=result,ip_address=request.headers.get('X-Forwarded-For',request.remote_addr)))
def visible_orders():
    u=me(); q=Order.query.filter_by(store_id=u.store_id)
    if u.role=='customer': q=q.filter_by(customer_id=u.id)
    elif u.role=='service': q=q.filter_by(customer_service_id=u.id)
    elif u.role=='photographer': q=q.filter_by(photographer_id=u.id)
    elif u.role=='retoucher': q=q.filter_by(retoucher_id=u.id)
    return q.order_by(Order.created_at.desc()).all()
def get_order(oid):
    o=Order.query.get_or_404(oid); u=me()
    if o.store_id!=u.store_id: abort(404)
    if u.role=='customer' and o.customer_id!=u.id: abort(404)
    if u.role=='service' and o.customer_service_id!=u.id: abort(404)
    if u.role=='photographer' and o.photographer_id!=u.id: abort(404)
    if u.role=='retoucher' and o.retoucher_id!=u.id: abort(404)
    if o.closed: return o
    return o
def paid(o,n): return Payment.query.filter_by(order_id=o.id,sequence=n,status='paid').first() is not None
def quota(o): return o.retouch_quota+sum(a.requested_count for a in AddonRequest.query.filter_by(order_id=o.id,status='confirmed').all())
def live_photos(o): return Photo.query.filter_by(order_id=o.id,deleted_at=None).all()
def current_versions(p): return PhotoVersion.query.filter_by(photo_id=p.id).order_by(PhotoVersion.version_no.desc()).all()
def latest_version(p): return PhotoVersion.query.filter_by(photo_id=p.id).order_by(PhotoVersion.version_no.desc()).first()

@bp.app_context_processor
def inject(): return {'current_user':me(),'role_names':ROLES,'now_utc':datetime.utcnow()}

@bp.after_app_request
def audit_mutations(response):
    # Central audit trail for all authenticated state-changing requests; never record form values/passwords.
    u=me()
    if u and (request.method in ('POST','PUT','PATCH','DELETE') or request.endpoint in ('main.home','main.order_detail','main.preview','main.raw_download','main.final_download','main.order_logs','main.admin_logs')) and request.endpoint not in ('static',):
        try:
            view_args=request.view_args or {}
            oid=view_args.get('oid')
            order=db.session.get(Order,oid) if oid else None
            if order is None and view_args.get('aid'):
                addon=db.session.get(AddonRequest,view_args['aid']); order=db.session.get(Order,addon.order_id) if addon else None
            if order is None and view_args.get('rid'):
                rev=db.session.get(RevisionRequest,view_args['rid']); order=db.session.get(Order,rev.order_id) if rev else None
            if order is None and view_args.get('tid'):
                task=db.session.get(WorkTask,view_args['tid']); order=db.session.get(Order,task.order_id) if task and task.order_id else None
            action=('HTTP操作：' if request.method in ('POST','PUT','PATCH','DELETE') else '页面/文件访问：')+str(request.endpoint or request.path)
            db.session.add(ActivityLog(order_id=order.id if order else None,actor_id=u.id,actor_role=u.role,actor_username=u.username,action=action,target=order.code if order else request.path,detail=f'{request.method} {request.path}',result='success' if response.status_code < 400 else 'blocked_or_failed',http_status=response.status_code,ip_address=request.headers.get('X-Forwarded-For',request.remote_addr)))
            db.session.commit()
        except Exception:
            db.session.rollback(); current_app.logger.exception('Audit log write failed')
    return response
@bp.route('/')
@login_required
def home():
    u=me(); orders=visible_orders()
    tasks=WorkTask.query.filter_by(assigned_to=u.id).order_by(WorkTask.due_at.asc().nullslast()).all()
    appointments=[o for o in orders if o.appointment_at and not o.closed and o.appointment_status!='cancelled']
    return render_template('dashboard.html',orders=orders,packages=Package.query.filter_by(store_id=u.store_id).all(),payments=Payment.query.join(Order).filter(Order.store_id==u.store_id).all(),photos=Photo.query.join(Order).filter(Order.store_id==u.store_id),annotations=Annotation.query.join(Order).filter(Order.store_id==u.store_id),logs=ActivityLog.query.filter(ActivityLog.order_id.in_(db.session.query(Order.id).filter_by(store_id=u.store_id))).order_by(ActivityLog.created_at.desc()).limit(100).all(),users=User.query.filter_by(store_id=u.store_id).all(),tasks=tasks,appointments=appointments,all_tasks=WorkTask.query.filter_by(store_id=u.store_id).order_by(WorkTask.due_at.asc()).limit(100).all())
@bp.route('/login',methods=['GET','POST'])
def login():
    if request.method=='POST':
        u=User.query.filter_by(username=request.form.get('username','')).first()
        if u and u.active and u.check_password(request.form.get('password','')):
            session.clear(); session['uid']=u.id; flash('登录成功。','success'); return redirect(url_for('main.home'))
        flash('账号或密码错误。','danger')
    return render_template('login.html')
@bp.route('/logout',methods=['POST'])
@login_required
def logout():
    log('退出登录'); db.session.commit(); session.clear(); return redirect(url_for('main.login'))


@bp.route('/guide/done', methods=['POST'])
@roles('customer')
def guide_done():
    u=me(); u.guide_completed=True; db.session.commit(); log('客户首次使用引导完成'); db.session.commit()
    return redirect(url_for('main.home'))

@bp.route('/guide/reopen', methods=['POST'])
@roles('customer')
def guide_reopen():
    u=me(); u.guide_completed=False; db.session.commit(); log('客户重新打开使用引导'); db.session.commit()
    return redirect(url_for('main.home'))

@bp.route('/tasks/create', methods=['POST'])
@roles('admin')
def task_create():
    try:
        assignee=User.query.filter_by(id=int(request.form['assigned_to']),store_id=me().store_id,active=True).first_or_404()
        due=datetime.fromisoformat(request.form['due_at']) if request.form.get('due_at') else None
    except (ValueError,KeyError): abort(400)
    oid=int(request.form['order_id']) if request.form.get('order_id') else None
    order=get_order(oid) if oid else None
    t=WorkTask(store_id=me().store_id,order_id=order.id if order else None,assigned_to=assignee.id,created_by=me().id,title=request.form.get('title','').strip(),description=request.form.get('description','').strip(),due_at=due)
    if not t.title or assignee.role not in ('service','photographer','retoucher'): abort(400)
    db.session.add(t); db.session.flush(); log('创建工作任务',order,f'任务#{t.id} 分配给{assignee.username}：{t.title}'); db.session.commit()
    flash('任务已分配。','success'); return redirect(url_for('main.home'))

@bp.route('/tasks/<int:tid>/status', methods=['POST'])
@login_required
def task_status(tid):
    t=WorkTask.query.filter_by(id=tid,store_id=me().store_id).first_or_404()
    if me().role not in ('admin','service','photographer','retoucher') or (me().role!='admin' and t.assigned_to!=me().id): abort(403)
    status=request.form.get('status')
    if status not in ('todo','doing','done'): abort(400)
    t.status=status; o=db.session.get(Order,t.order_id) if t.order_id else None
    log('更新任务状态',o,f'任务#{t.id} -> {status}'); db.session.commit()
    return redirect(url_for('main.home'))

@bp.route('/admin/logs')
@roles('admin')
def admin_logs():
    q=ActivityLog.query.join(User,ActivityLog.actor_id==User.id).filter(User.store_id==me().store_id)
    role=request.args.get('role','').strip(); username=request.args.get('username','').strip(); action=request.args.get('action','').strip()
    start=request.args.get('start','').strip(); end=request.args.get('end','').strip()
    if role: q=q.filter(ActivityLog.actor_role==role)
    if username: q=q.filter(ActivityLog.actor_username.ilike(f'%{username}%'))
    if action: q=q.filter(ActivityLog.action.ilike(f'%{action}%'))
    try:
        if start: q=q.filter(ActivityLog.created_at>=datetime.fromisoformat(start))
        if end: q=q.filter(ActivityLog.created_at<datetime.fromisoformat(end)+timedelta(days=1))
    except ValueError: abort(400)
    rows=q.order_by(ActivityLog.created_at.desc()).limit(500).all()
    return render_template('admin_logs.html',rows=rows,filters={'role':role,'username':username,'action':action,'start':start,'end':end})

@bp.route('/orders/<int:oid>/messages', methods=['POST'])
@login_required
def send_message(oid):
    u=me()
    if u.role not in ('customer','service'): abort(403,description='系统内与客户直接沟通仅限客服和客户本人')
    o=get_order(oid)
    # Only customer-service staff may initiate/respond to customer communication; customers may reply to their assigned service.
    if o.closed: abort(410)
    if u.role=='service':
        recipient=User.query.filter_by(id=o.customer_id,role='customer',store_id=o.store_id,active=True).first_or_404()
    elif u.role=='customer':
        if o.customer_id!=u.id or not o.customer_service_id: abort(403)
        recipient=User.query.filter_by(id=o.customer_service_id,role='service',store_id=o.store_id,active=True).first_or_404()
    else: abort(403,description='系统内与客户直接沟通仅限客服和客户本人')
    body=request.form.get('body','').strip()
    if not body or len(body)>2000: abort(400)
    db.session.add(Message(order_id=o.id,sender_id=u.id,recipient_id=recipient.id,body=body)); log('客户沟通消息',o,f'发送给{recipient.display_name}，内容长度{len(body)}')
    db.session.commit(); flash('消息已发送。','success'); return redirect(url_for('main.order_detail',oid=oid))

@bp.route('/packages/create',methods=['POST'])
@roles('admin')
def package_create():
    p=Package(store_id=me().store_id,name=request.form['name'].strip(),price=int(request.form['price']),retouch_quota=int(request.form['quota']),raw_included=True,description=request.form.get('description','').strip())
    if p.price<0 or p.retouch_quota<0: abort(400)
    db.session.add(p); db.session.flush(); log('套餐新增',None,f'{p.name} / {p.price} / {p.retouch_quota}'); db.session.commit(); flash('套餐已新增','success'); return redirect(url_for('main.home'))
@bp.route('/packages/<int:pid>/toggle',methods=['POST'])
@roles('admin')
def package_toggle(pid):
    p=Package.query.filter_by(id=pid,store_id=me().store_id).first_or_404(); p.active=not p.active; log('套餐上下架',None,f'{p.name}: {p.active}'); db.session.commit(); return redirect(url_for('main.home'))
@bp.route('/orders/create',methods=['POST'])
@roles('customer','admin')
def order_create():
    p=Package.query.filter_by(id=int(request.form['package_id']),store_id=me().store_id,active=True).first_or_404()
    customer=me() if me().role=='customer' else User.query.filter_by(id=int(request.form['customer_id']),role='customer',store_id=me().store_id).first_or_404()
    def assigned(field,role):
        val=request.form.get(field)
        if not val:return None
        return User.query.filter_by(id=int(val),role=role,store_id=me().store_id,active=True).first_or_404().id
    ap=None
    if request.form.get('appointment_at'):
        try: ap=datetime.fromisoformat(request.form['appointment_at'])
        except ValueError: abort(400)
    album_code=''.join(secrets.choice(string.ascii_uppercase+string.digits) for _ in range(8))
    o=Order(code='LS'+datetime.now().strftime('%y%m%d%H%M%S')+uuid.uuid4().hex[:4].upper(),store_id=me().store_id,customer_id=customer.id,package_id=p.id,package_name=p.name,package_price=p.price,retouch_quota=p.retouch_quota,raw_included=True,package_description=p.description,album_password_hash=generate_password_hash(album_code),album_password_code=album_code,appointment_at=ap,customer_service_id=assigned('service_id','service'),photographer_id=assigned('photographer_id','photographer'),retoucher_id=assigned('retoucher_id','retoucher'))
    db.session.add(o); db.session.flush()
    # V2.2 未规定三笔款项比例；先建立三笔待配置应收，避免擅自按固定比例拆分。
    amounts=[0,0,0]
    for i,a in enumerate(amounts,1): db.session.add(Payment(order_id=o.id,sequence=i,amount=a))
    log('创建订单',o,f'套餐权益快照：{p.name} / 精修{p.retouch_quota} / 原片{p.raw_included}'); db.session.commit(); flash('订单创建成功，三笔应收款已生成。','success'); return redirect(url_for('main.order_detail',oid=o.id))
@bp.route('/orders/<int:oid>')
@login_required
def order_detail(oid):
    o=get_order(oid); photos=live_photos(o); versions={p.id:current_versions(p) for p in photos}
    payments=Payment.query.filter_by(order_id=o.id).order_by(Payment.sequence).all()
    selections=SelectionList.query.filter_by(order_id=o.id).order_by(SelectionList.revision.desc()).all()
    annotations=Annotation.query.filter_by(order_id=o.id).order_by(Annotation.created_at.desc()).all()
    addons=AddonRequest.query.filter_by(order_id=o.id).all(); batches=DeliveryBatch.query.filter_by(order_id=o.id).order_by(DeliveryBatch.batch_no.desc()).all()
    batch_items={b.id:DeliveryItem.query.filter_by(batch_id=b.id).all() for b in batches}
    messages=Message.query.filter_by(order_id=o.id).order_by(Message.created_at.asc()).all()
    revisions=RevisionRequest.query.filter_by(order_id=o.id).order_by(RevisionRequest.created_at.desc()).all()
    delivered_version_ids={x[0] for x in db.session.query(DeliveryItem.version_id).join(DeliveryBatch).filter(DeliveryBatch.order_id==o.id,DeliveryBatch.status=='confirmed').all()}
    acceptance=CustomerAcceptance.query.filter_by(order_id=o.id).first()
    has_retouch=PhotoVersion.query.join(Photo).filter(Photo.order_id==o.id,PhotoVersion.kind.in_(['retouch','revision'])).first() is not None
    active_selection=SelectionList.query.filter_by(order_id=o.id).order_by(SelectionList.revision.desc()).first()
    current_selected_ids=[x.photo_id for x in SelectionItem.query.filter_by(selection_id=active_selection.id).all()] if active_selection else []
    if me().role=='admin' and not o.album_password_code:
        code=''.join(secrets.choice(string.ascii_uppercase+string.digits) for _ in range(8))
        o.album_password_code=code; o.album_password_hash=generate_password_hash(code); db.session.commit()
    second_payment_paid=paid(o,2)
    return render_template('order.html',o=o,package=db.session.get(Package,o.package_id) if o.package_id else None,photos=photos,versions=versions,payments=payments,selections=selections,annotations=annotations,addons=addons,batches=batches,batch_items=batch_items,quota=quota(o),staff=User.query.filter_by(store_id=me().store_id).all(),messages=messages,album_password_code=(o.album_password_code if me().role=='admin' else None),revisions=revisions,acceptance=acceptance,has_retouch=has_retouch,selected_ids=current_selected_ids,active_selection=active_selection,delivered_version_ids=delivered_version_ids,second_payment_paid=second_payment_paid)
@bp.route('/orders/<int:oid>/assign',methods=['POST'])
@roles('admin')
def assign(oid):
    o=get_order(oid)
    for field,role in [('service_id','service'),('photographer_id','photographer'),('retoucher_id','retoucher')]:
        v=request.form.get(field); setattr(o,{'service_id':'customer_service_id','photographer_id':'photographer_id','retoucher_id':'retoucher_id'}[field],User.query.filter_by(id=int(v),role=role,store_id=o.store_id).first_or_404().id if v else None)
    log('人员分配',o,'更新订单人员'); db.session.commit(); return redirect(url_for('main.order_detail',oid=oid))
@bp.route('/orders/<int:oid>/pay/<int:seq>',methods=['POST'])
@roles('admin')
def confirm_payment(oid,seq):
    o=get_order(oid); p=Payment.query.filter_by(order_id=o.id,sequence=seq).first_or_404()
    from decimal import Decimal, InvalidOperation
    try:
        amount=Decimal(request.form.get('amount','0')).quantize(Decimal('0.01'))
        if amount<=0: raise ValueError()
    except (InvalidOperation, ValueError):
        flash('请填写大于 0 的本笔实际到账金额。','danger'); return redirect(url_for('main.order_detail',oid=oid))
    if p.status!='paid':
        p.amount=int(amount*100); p.status='paid'; p.paid_at=datetime.utcnow(); p.confirmed_by=me().id; p.channel=request.form.get('channel','offline')
        log('到账确认',o,f'第{seq}笔 / {p.amount}分 / {p.channel}')
    try: db.session.commit()
    except StaleDataError:
        db.session.rollback(); flash('该款项已被其他管理员更新，请刷新后核对。','warning'); return redirect(url_for('main.order_detail',oid=oid))
    return redirect(url_for('main.order_detail',oid=oid))
@bp.route('/orders/<int:oid>/stage/shoot',methods=['POST'])
@roles('admin')
def shoot_stage(oid):
    o=get_order(oid)
    if o.appointment_status!='active': flash('该预约已撤销或正在撤销处理中，不能进入拍摄。','danger'); return redirect(url_for('main.order_detail',oid=oid))
    if not paid(o,1): flash('拦截：第一笔款项未到账，不能进入拍摄。','danger'); return redirect(url_for('main.order_detail',oid=oid))
    o.stage='拍摄中'; log('进入拍摄阶段',o); db.session.commit(); return redirect(url_for('main.order_detail',oid=oid))
@bp.route('/orders/<int:oid>/album-password',methods=['POST'])
@roles('admin')
def album_password(oid):
    o=get_order(oid)
    if o.closed: abort(410)
    code=''.join(secrets.choice(string.ascii_uppercase+string.digits) for _ in range(8))
    o.album_password_code=code; o.album_password_hash=generate_password_hash(code); o.album_password_used=False
    log('相册密码重置',o,'管理员重新生成8位相册密码'); db.session.commit()
    flash('已重新生成8位相册密码，请由管理员告知顾客。','success')
    return redirect(url_for('main.order_detail',oid=oid))
@bp.route('/orders/<int:oid>/album-unlock',methods=['POST'])
@roles('customer')
def album_unlock(oid):
    o=get_order(oid)
    if not o.album_password_hash or not check_password_hash(o.album_password_hash,request.form.get('password','')): flash('相册密码错误。','danger')
    else: session.permanent=True; session[f'album:{o.id}']=True; o.album_password_used=True; log('客户相册验证',o,'验证成功'); db.session.commit(); flash('相册已解锁，本次登录无需重复输入密码。','success')
    return redirect(url_for('main.order_detail',oid=oid))

def require_album(o):
    if me().role=='customer' and not session.get(f'album:{o.id}'): abort(403,description='请先通过本订单相册密码验证')
@bp.route('/orders/<int:oid>/upload',methods=['POST'])
@roles('photographer','retoucher','admin')
def upload_photo(oid):
    o=get_order(oid)
    if o.closed: abort(410)
    if o.appointment_status!='active': abort(403,description='预约已撤销或正在撤销处理中，不能继续上传照片。')
    require_album(o)
    f=request.files.get('file'); code=request.form.get('code','').strip() or 'IMG-'+uuid.uuid4().hex[:8].upper(); kind=request.form.get('kind','sample')
    if not f or not f.filename: abort(400)
    ext=f.filename.rsplit('.',1)[-1].lower() if '.' in f.filename else ''
    if ext not in ALLOWED: flash('不支持的文件格式。','danger'); return redirect(url_for('main.order_detail',oid=oid))
    if kind not in ('original','sample','retouch','revision'): abort(400)
    if me().role=='photographer' and kind not in ('original','sample'): abort(403)
    if me().role=='retoucher' and kind not in ('retouch','revision'): abort(403)
    folder=os.path.join(current_app.config['UPLOAD_FOLDER'],str(o.id)); os.makedirs(folder,exist_ok=True)
    data=f.read(); digest=hashlib.sha256(data).hexdigest(); f.seek(0)
    photo=Photo.query.filter_by(order_id=o.id,code=code,deleted_at=None).first()
    if not photo and kind in ('retouch','revision'): abort(400,description='精修/返修必须关联已有固定照片编号')
    if not photo: photo=Photo(order_id=o.id,code=code); db.session.add(photo); db.session.flush()
    source_id=None
    if kind=='revision':
        try: source_id=int(request.form.get('source_version_id',''))
        except ValueError: abort(400,description='返修上传必须选择客户申请返修的具体版本')
        source=PhotoVersion.query.filter_by(id=source_id,photo_id=photo.id).first_or_404()
        if source.kind not in ('retouch','revision'): abort(400,description='返修来源必须是精修或返修版本')
    vno=(db.session.query(db.func.max(PhotoVersion.version_no)).filter_by(photo_id=photo.id).scalar() or 0)+1
    name=f'{photo.id}_{vno}_{uuid.uuid4().hex}.{ext}'; path=os.path.join(folder,name); f.save(path)
    ver=PhotoVersion(photo_id=photo.id,version_no=vno,kind=kind,file_path=path,sha256=digest,uploaded_by=me().id,source_version_id=source_id); db.session.add(ver)
    if kind in ('retouch','revision'):
        a=CustomerAcceptance.query.filter_by(order_id=o.id).first()
        if a: a.status='pending'; a.accepted_at=None; a.accepted_by=None
    if kind=='original' and not photo.original_path: photo.original_path=path; photo.sha256=digest
    if kind=='sample': o.stage='样片已发布'
    log('照片版本上传',o,f'{code} V{vno} {kind} SHA256:{digest}')
    try: db.session.commit()
    except (IntegrityError,StaleDataError):
        db.session.rollback()
        if os.path.exists(path): os.remove(path)
        abort(409,description='版本号或订单状态发生并发冲突，请刷新后重新上传')
    flash(f'上传成功：{code} V{vno}','success'); return redirect(url_for('main.order_detail',oid=oid))
@bp.route('/orders/<int:oid>/upload-batch',methods=['POST'])
@roles('photographer','retoucher','admin')
def upload_batch(oid):
    o=get_order(oid)
    if o.closed: abort(410)
    files=request.files.getlist('files')
    kind=request.form.get('kind','sample')
    if kind not in ('original','sample','retouch'): abort(400,description='批量上传暂不支持返修；返修请逐张选择对应来源版本')
    if me().role=='photographer' and kind not in ('original','sample'): abort(403)
    if me().role=='retoucher' and kind not in ('retouch',): abort(403)
    files=[f for f in files if f and f.filename]
    if not files: flash('请至少选择一张照片。','warning'); return redirect(url_for('main.order_detail',oid=oid))
    folder=os.path.join(current_app.config['UPLOAD_FOLDER'],str(o.id)); os.makedirs(folder,exist_ok=True)
    success=[]; failed=[]
    for f in files:
        ext=f.filename.rsplit('.',1)[-1].lower() if '.' in f.filename else ''
        if ext not in ALLOWED:
            failed.append(f.filename+'（格式不支持）'); continue
        try:
            data=f.read(); digest=hashlib.sha256(data).hexdigest(); f.seek(0)
            stem=secure_filename(f.filename.rsplit('.',1)[0])[:24] or 'PHOTO'
            code=request.form.get('code','').strip() or f'{stem.upper()}-{uuid.uuid4().hex[:5].upper()}'
            photo=Photo.query.filter_by(order_id=o.id,code=code,deleted_at=None).first()
            if not photo: photo=Photo(order_id=o.id,code=code); db.session.add(photo); db.session.flush()
            vno=(db.session.query(db.func.max(PhotoVersion.version_no)).filter_by(photo_id=photo.id).scalar() or 0)+1
            name=f'{photo.id}_{vno}_{uuid.uuid4().hex}.{ext}'; path=os.path.join(folder,name); f.save(path)
            db.session.add(PhotoVersion(photo_id=photo.id,version_no=vno,kind=kind,file_path=path,sha256=digest,uploaded_by=me().id))
            if kind in ('retouch','revision'):
                a=CustomerAcceptance.query.filter_by(order_id=o.id).first()
                if a: a.status='pending'; a.accepted_at=None; a.accepted_by=None
            if kind=='original' and not photo.original_path: photo.original_path=path; photo.sha256=digest
            if kind=='sample': o.stage='样片已发布'
            log('批量照片上传',o,f'{code} V{vno} {kind} SHA256:{digest}'); success.append(f.filename)
        except Exception:
            failed.append(f.filename+'（上传失败）')
    db.session.commit()
    flash(f'批量上传完成：成功 {len(success)} 张，失败 {len(failed)} 张。','success' if not failed else 'warning')
    if failed: flash('失败文件：'+'；'.join(failed),'danger')
    return redirect(url_for('main.order_detail',oid=oid))

@bp.route('/orders/<int:oid>/raw/<int:vid>')
@roles('customer')
def raw_download(oid,vid):
    o=get_order(oid); require_album(o)
    # 原片与精修交付分开管理：第二笔款到账后，所有原片版本均可下载；归档不撤销下载权。
    if not paid(o,2): abort(403,description='请先完成第二笔款项支付')
    v=PhotoVersion.query.join(Photo).filter(PhotoVersion.id==vid,PhotoVersion.kind=='original',Photo.order_id==o.id,Photo.deleted_at==None).first_or_404()
    if not os.path.isfile(v.file_path): abort(404)
    return send_file(v.file_path,as_attachment=True)

@bp.route('/orders/<int:oid>/raw-download-all')
@roles('customer')
def raw_download_all(oid):
    o=get_order(oid); require_album(o)
    if not paid(o,2): abort(403,description='请先完成第二笔款项支付')
    versions=PhotoVersion.query.join(Photo).filter(Photo.order_id==o.id,PhotoVersion.kind=='original',Photo.deleted_at==None).order_by(Photo.id,PhotoVersion.version_no).all()
    existing=[v for v in versions if os.path.isfile(v.file_path)]
    if not existing: abort(404,description='暂无可下载的原片')
    buf=io.BytesIO()
    with zipfile.ZipFile(buf,'w',zipfile.ZIP_DEFLATED) as zf:
        for v in existing:
            photo=db.session.get(Photo,v.photo_id)
            ext=os.path.splitext(v.file_path)[1]
            zf.write(v.file_path, f'{photo.code}_V{v.version_no}{ext}')
    buf.seek(0)
    return send_file(buf,as_attachment=True,download_name=f'{o.code}_全部原片.zip',mimetype='application/zip')

@bp.route('/orders/<int:oid>/appointment/update',methods=['POST'])
@roles('customer')
def appointment_update(oid):
    o=get_order(oid)
    if o.closed or o.appointment_status!='active' or o.stage in ('拍摄中','待精修','待验收','已完结'):
        abort(403,description='当前订单阶段不支持客户自行修改预约，请联系专属客服。')
    raw=request.form.get('appointment_at','').strip()
    try: ap=datetime.fromisoformat(raw)
    except ValueError: abort(400,description='请填写有效预约时间。')
    if ap <= datetime.now():
        flash('预约时间必须晚于当前时间。','danger'); return redirect(url_for('main.order_detail',oid=oid))
    old=o.appointment_at; o.appointment_at=ap; o.appointment_note=request.form.get('note','').strip()
    log('客户修改预约时间',o,f'{old} -> {ap}；备注：{o.appointment_note}')
    db.session.commit(); flash('预约时间已更新，系统已记录变更。','success')
    return redirect(url_for('main.order_detail',oid=oid))

@bp.route('/orders/<int:oid>/appointment/cancel',methods=['POST'])
@roles('customer')
def appointment_cancel(oid):
    o=get_order(oid)
    if o.closed or o.appointment_status!='active' or o.stage in ('拍摄中','待精修','待验收','已完结'):
        abort(403,description='当前订单阶段不能直接撤销预约，请联系专属客服。')
    reason=request.form.get('reason','').strip()
    if len(reason)<2:
        flash('请填写撤销原因。','warning'); return redirect(url_for('main.order_detail',oid=oid))
    if not paid(o,1):
        o.appointment_status='cancelled'; o.appointment_note=reason; o.stage='预约已撤销'
        log('客户撤销预约',o,reason); db.session.commit(); flash('预约已撤销。','success')
    else:
        o.appointment_status='cancel_requested'; o.appointment_note=reason
        log('客户申请撤销预约',o,reason); db.session.commit(); flash('已提交撤销申请。因首款已到账，需要客服/管理员确认退款及撤销。','info')
    return redirect(url_for('main.order_detail',oid=oid))

@bp.route('/orders/<int:oid>/appointment/cancel-confirm',methods=['POST'])
@roles('admin','service')
def appointment_cancel_confirm(oid):
    o=get_order(oid)
    if o.appointment_status!='cancel_requested': abort(409)
    o.appointment_status='cancelled'; o.stage='预约已撤销'; log('工作人员确认撤销预约',o,request.form.get('note',''))
    db.session.commit(); flash('预约撤销已确认。请线下完成退款/结算流程（如适用）。','success')
    return redirect(url_for('main.order_detail',oid=oid))

@bp.route('/orders/<int:oid>/selection',methods=['POST'])
@roles('customer')
def submit_selection(oid):
    o=get_order(oid); require_album(o)
    if not paid(o,2): abort(403,description='请先完成第二笔款项支付，到账后即可预览样片并选片。')
    if o.closed: abort(403,description='订单已归档，不能修改选片；已交付照片仍可下载')
    if not PhotoVersion.query.join(Photo).filter(Photo.order_id==o.id,PhotoVersion.kind=='sample').first():
        abort(403,description='摄影师尚未发布样片，暂不能选片')
    ids=list(dict.fromkeys(int(x) for x in request.form.getlist('photo_ids')))
    valid={p.id for p in live_photos(o)}
    if any(x not in valid for x in ids): abort(400)
    current=SelectionList.query.filter_by(order_id=o.id).order_by(SelectionList.revision.desc()).first()
    existing={x.photo_id for x in SelectionItem.query.filter_by(selection_id=current.id).all()} if current else set()
    cumulative=(existing | set(ids)) if o.selection_locked else set(ids)
    if len(cumulative)>quota(o):
        flash(f'累计选片超额：当前额度 {quota(o)} 张，已选 {len(existing)} 张。','danger'); return redirect(url_for('main.order_detail',oid=oid))
    if not cumulative:
        flash('请至少选择一张照片后再提交。','warning'); return redirect(url_for('main.order_detail',oid=oid))
    rev=(db.session.query(db.func.max(SelectionList.revision)).filter_by(order_id=o.id).scalar() or 0)+1
    if current: current.status='superseded'
    sl=SelectionList(order_id=o.id,revision=rev,created_by=me().id,status='locked',reason=f'累计选片快照；本次变更后共 {len(cumulative)} 张')
    db.session.add(sl); db.session.flush()
    for pid in sorted(cumulative): db.session.add(SelectionItem(selection_id=sl.id,photo_id=pid))
    o.selection_locked=True; o.stage='待精修'
    acceptance=CustomerAcceptance.query.filter_by(order_id=o.id).first()
    if acceptance: acceptance.status='pending'; acceptance.accepted_at=None; acceptance.accepted_by=None
    log('选片累计提交',o,f'清单R{rev}，累计{len(cumulative)}张，本次变更后共{len(cumulative)}张')
    try: db.session.commit()
    except (IntegrityError,StaleDataError):
        db.session.rollback(); abort(409,description='选片清单已被其他请求更新，请刷新订单后核对')
    flash(f'提交成功：当前累计选片 {len(cumulative)} 张，还可选择 {quota(o)-len(cumulative)} 张。','success')
    return redirect(url_for('main.order_detail',oid=oid))

@bp.route('/orders/<int:oid>/accept',methods=['POST'])
@roles('customer')
def customer_accept(oid):
    o=get_order(oid); require_album(o)
    if o.closed: abort(403)
    has_retouch=PhotoVersion.query.join(Photo).filter(Photo.order_id==o.id,PhotoVersion.kind.in_(['retouch','revision'])).first()
    if not has_retouch: abort(403,description='尚无可供验收的精修版本')
    active=SelectionList.query.filter_by(order_id=o.id,status='locked').order_by(SelectionList.revision.desc()).first()
    selected_ids={x[0] for x in db.session.query(SelectionItem.photo_id).filter_by(selection_id=active.id).all()} if active else set()
    ready_ids={x[0] for x in db.session.query(PhotoVersion.photo_id).join(Photo).filter(Photo.order_id==o.id,PhotoVersion.kind.in_(['retouch','revision'])).all()}
    if not selected_ids or not selected_ids.issubset(ready_ids): abort(403,description='仍有已选照片尚未上传精修版本，暂不能验收')
    if RevisionRequest.query.filter_by(order_id=o.id).filter(RevisionRequest.status!='done').count():
        flash('仍有返修申请未完成，请完成返修后再验收。','warning'); return redirect(url_for('main.order_detail',oid=oid))
    a=CustomerAcceptance.query.filter_by(order_id=o.id).first()
    if not a: a=CustomerAcceptance(order_id=o.id); db.session.add(a)
    a.status='accepted'; a.accepted_by=me().id; a.accepted_at=datetime.utcnow()
    log('客户确认精修验收',o,'客户明确确认当前已上传的精修/返修版本；该操作与尾款支付相互独立')
    db.session.commit(); flash('验收确认已记录。尾款支付仍单独处理。','success')
    return redirect(url_for('main.order_detail',oid=oid))
@bp.route('/orders/<int:oid>/selection/reopen',methods=['POST'])
@roles('admin')
def reopen_selection(oid):
    o=get_order(oid); reason=request.form.get('reason','').strip()
    if not o.selection_locked or len(reason)<4: flash('清单未锁定或重开原因过短。','danger'); return redirect(url_for('main.order_detail',oid=oid))
    old=SelectionList.query.filter_by(order_id=o.id,status='locked').order_by(SelectionList.revision.desc()).first()
    if old: old.status='reopened'; old.reason=reason
    o.selection_locked=False; log('选片清单重开',o,reason)
    try: db.session.commit()
    except StaleDataError:
        db.session.rollback(); abort(409,description='清单状态已被其他管理员修改，请刷新后重试')
    return redirect(url_for('main.order_detail',oid=oid))
@bp.route('/orders/<int:oid>/addon',methods=['POST'])
@roles('customer')
def addon_request(oid):
    o=get_order(oid); n=int(request.form.get('count',0))
    if n<1 or n>100: abort(400)
    db.session.add(AddonRequest(order_id=o.id,requested_count=n,note=request.form.get('note',''))); log('加购申请',o,f'申请增加{n}张'); db.session.commit(); return redirect(url_for('main.order_detail',oid=oid))
@bp.route('/addons/<int:aid>/confirm',methods=['POST'])
@roles('service')
def addon_confirm(aid):
    a=AddonRequest.query.get_or_404(aid); o=get_order(a.order_id)
    if a.status!='pending': abort(409)
    a.status='confirmed'; a.confirmed_by=me().id; log('加购确认',o,f'新增精修额度{a.requested_count}'); db.session.commit(); return redirect(url_for('main.order_detail',oid=o.id))
@bp.route('/orders/<int:oid>/annotation',methods=['POST'])
@roles('customer')
def annotation_add(oid):
    o=get_order(oid)
    if o.closed: abort(410)
    require_album(o); pid=int(request.form['photo_id']); vid=int(request.form['version_id'])
    p=Photo.query.filter_by(id=pid,order_id=o.id,deleted_at=None).first_or_404(); v=PhotoVersion.query.filter_by(id=vid,photo_id=p.id).first_or_404()
    x=request.form.get('x'); y=request.form.get('y'); body=request.form.get('body','').strip()
    if not body: abort(400)
    if bool(x) != bool(y): abort(400,description='点位批注必须同时提供 X 和 Y 坐标')
    try: xf=float(x) if x else None; yf=float(y) if y else None
    except ValueError: abort(400)
    if xf is not None and not (0 <= xf <= 1 and 0 <= yf <= 1): abort(400,description='点位坐标必须为 0 到 1 的归一化比例')
    kind='point' if xf is not None else 'text'
    db.session.add(Annotation(order_id=o.id,photo_id=p.id,version_id=v.id,kind=kind,body=body,x=xf,y=yf,geometry=request.form.get('geometry'),created_by=me().id))
    log('照片批注',o,f'{p.code} V{v.version_no} {body}'); db.session.commit(); return redirect(url_for('main.order_detail',oid=oid))
@bp.route('/annotations/<int:aid>/status',methods=['POST'])
@roles('retoucher','admin')
def annotation_status(aid):
    a=Annotation.query.get_or_404(aid); o=get_order(a.order_id)
    if o.closed: abort(410)
    a.status=request.form.get('status','done')
    if a.status not in ('pending','done'): abort(400)
    log('批注处理状态',o,f'批注#{aid} -> {a.status}'); db.session.commit(); return redirect(url_for('main.order_detail',oid=o.id))

@bp.route('/orders/<int:oid>/revision-request', methods=['POST'])
@roles('customer')
def revision_request(oid):
    o=get_order(oid)
    was_archived=o.closed
    if not was_archived: require_album(o)
    if not o.selection_locked: abort(403)
    pid=int(request.form.get('photo_id',0)); vid=int(request.form.get('version_id',0)); body=request.form.get('body','').strip()
    photo=Photo.query.filter_by(id=pid,order_id=o.id,deleted_at=None).first_or_404()
    version=PhotoVersion.query.filter_by(id=vid,photo_id=photo.id).first_or_404()
    if version.kind not in ('retouch','revision') or not body: abort(400)
    if was_archived and not DeliveryItem.query.join(DeliveryBatch).filter(DeliveryBatch.order_id==o.id,DeliveryBatch.status=='confirmed',DeliveryItem.version_id==version.id).first(): abort(403,description='归档订单仅可针对已交付版本申请售后返修')
    r=RevisionRequest(order_id=o.id,photo_id=photo.id,version_id=version.id,customer_id=me().id,body=body)
    a=CustomerAcceptance.query.filter_by(order_id=o.id).first()
    if a: a.status='pending'; a.accepted_at=None; a.accepted_by=None
    if was_archived: o.closed=False; o.stage='售后返修中'
    db.session.add(r); log('提交返修申请',o,f'{photo.code} V{version.version_no}，申请关联指定版本'); db.session.commit()
    flash('返修申请已提交，客服/修图师将按流程跟进。','success'); return redirect(url_for('main.order_detail',oid=oid))

@bp.route('/revision-requests/<int:rid>/status', methods=['POST'])
@roles('retoucher','admin')
def revision_status(rid):
    r=RevisionRequest.query.get_or_404(rid); o=get_order(r.order_id)
    if o.closed: abort(410)
    status=request.form.get('status')
    if status not in ('pending','processing','done'): abort(400)
    if status=='done':
        revised=PhotoVersion.query.filter_by(photo_id=r.photo_id,kind='revision',source_version_id=r.version_id).filter(PhotoVersion.created_at>=r.created_at).first()
        if not revised: abort(409,description='请先上传以本次返修指定版本为来源的新返修版本，再标记完成')
    r.status=status; log('更新返修申请状态',o,f'返修申请#{r.id} -> {status}'); db.session.commit()
    return redirect(url_for('main.order_detail',oid=o.id))

@bp.route('/orders/<int:oid>/delivery',methods=['POST'])
@roles('admin')
def delivery_confirm(oid):
    o=get_order(oid)
    if not o.selection_locked:
        flash('选片清单尚未锁定，不能生成最终交付清单。','danger'); return redirect(url_for('main.order_detail',oid=oid))
    if RevisionRequest.query.filter_by(order_id=o.id).filter(RevisionRequest.status!='done').count():
        flash('仍有未完成的返修申请，暂不能确认最终交付。','danger'); return redirect(url_for('main.order_detail',oid=oid))
    acceptance=CustomerAcceptance.query.filter_by(order_id=o.id,status='accepted').first()
    if not acceptance:
        flash('客户尚未明确确认精修验收，不能锁定最終交付。尾款到账不代替验收。','warning'); return redirect(url_for('main.order_detail',oid=oid))
    items=request.form.getlist('version_ids'); selected=[]
    for raw in items:
        v=PhotoVersion.query.join(Photo).filter(PhotoVersion.id==int(raw),Photo.order_id==o.id,Photo.deleted_at==None).first_or_404()
        if v.kind not in ('retouch','revision'): abort(400)
        selected.append(v)
    if not selected: flash('请选择至少一个精修/返修版本。','danger'); return redirect(url_for('main.order_detail',oid=oid))
    photo_ids=[v.photo_id for v in selected]
    if len(photo_ids)!=len(set(photo_ids)):
        flash('同一照片在一个交付批次中只能指定一个版本。','danger'); return redirect(url_for('main.order_detail',oid=oid))
    locked_selection=SelectionList.query.filter_by(order_id=o.id,status='locked').order_by(SelectionList.revision.desc()).first()
    selected_photo_ids={x[0] for x in db.session.query(SelectionItem.photo_id).filter_by(selection_id=locked_selection.id).all()}
    if set(photo_ids)!=selected_photo_ids: abort(400,description='最终交付必须为当前锁定选片清单中的每张照片指定且仅指定一个版本')
    bn=(db.session.query(db.func.max(DeliveryBatch.batch_no)).filter_by(order_id=o.id).scalar() or 0)+1
    b=DeliveryBatch(order_id=o.id,batch_no=bn,confirmed_by=me().id); db.session.add(b); db.session.flush(); o.stage='待交付/已确认交付'
    for v in selected: db.session.add(DeliveryItem(batch_id=b.id,photo_id=v.photo_id,version_id=v.id))
    log('最终交付批次确认',o,f'批次{bn}，锁定版本ID：'+','.join(str(v.id) for v in selected))
    try: db.session.commit()
    except (IntegrityError,StaleDataError):
        db.session.rollback(); abort(409,description='交付批次或订单状态发生并发冲突，请刷新后重新确认')
    return redirect(url_for('main.order_detail',oid=oid))
@bp.route('/orders/<int:oid>/download/<int:vid>')
@roles('customer')
def final_download(oid,vid):
    o=get_order(oid)
    if not paid(o,3): abort(403,description='尾款未到账')
    confirmed_batches=[b.id for b in DeliveryBatch.query.filter_by(order_id=o.id,status='confirmed').all()]
    if not confirmed_batches: abort(403)
    allowed_ids=db.session.query(DeliveryItem.version_id).filter(DeliveryItem.batch_id.in_(confirmed_batches)).all()
    if vid not in {x[0] for x in allowed_ids}: abort(403)
    v=PhotoVersion.query.join(Photo).filter(PhotoVersion.id==vid,Photo.order_id==o.id,Photo.deleted_at==None).first_or_404()
    if not os.path.isfile(v.file_path): abort(404)
    return send_file(v.file_path,as_attachment=True)
@bp.route('/orders/<int:oid>/close',methods=['POST'])
@roles('admin')
def close_order(oid):
    o=get_order(oid)
    latest_batch=DeliveryBatch.query.filter_by(order_id=o.id,status='confirmed').order_by(DeliveryBatch.batch_no.desc()).first()
    acceptance=CustomerAcceptance.query.filter_by(order_id=o.id,status='accepted').first()
    pending=RevisionRequest.query.filter_by(order_id=o.id).filter(RevisionRequest.status!='done').count()
    if not paid(o,3) or not latest_batch or not acceptance or pending or (latest_batch and acceptance and latest_batch.created_at < acceptance.accepted_at):
        flash('订单归档需满足：尾款到账、客户验收后已生成最新交付批次、客户明确验收通过且无未完成返修。','danger'); return redirect(url_for('main.order_detail',oid=oid))
    o.closed=True; o.stage='已完结/已归档'
    log('订单归档',o,'订单业务流程完结；保留照片文件、交付版本和客户永久下载权限，不删除相册文件')
    try: db.session.commit()
    except StaleDataError:
        db.session.rollback(); abort(409,description='订单状态已被其他管理员更新，请刷新后重新核对')
    flash('订单已归档。客户仍可随时登录下载已确认交付的照片；历史业务记录与照片文件均予以保留。','success')
    return redirect(url_for('main.order_detail',oid=oid))
@bp.route('/orders/<int:oid>/logs')
@login_required
def order_logs(oid):
    o=get_order(oid); rows=ActivityLog.query.filter_by(order_id=o.id).order_by(ActivityLog.created_at.desc()).all()
    if me().role=='customer': rows=[r for r in rows if r.action in ('样片发布','照片批注','批注处理状态','提交返修申请','更新返修申请状态','最终交付批次确认')]
    return jsonify([{'time':r.created_at.isoformat(),'actor':db.session.get(User,r.actor_id).display_name,'action':r.action,'detail':r.detail} for r in rows])

@bp.route('/orders/<int:oid>/preview/<int:vid>')
@login_required
def preview(oid,vid):
    o=get_order(oid)
    if me().role=='customer' and not paid(o,2): abort(403,description='请先完成第二笔款项支付，到账后即可预览样片并选片。')
    if o.closed:
        allowed=set()
        for b in DeliveryBatch.query.filter_by(order_id=o.id,status='confirmed').all(): allowed.update(x.version_id for x in DeliveryItem.query.filter_by(batch_id=b.id).all())
        if vid not in allowed: abort(404)
    else: require_album(o)
    v=PhotoVersion.query.join(Photo).filter(PhotoVersion.id==vid,Photo.order_id==o.id,Photo.deleted_at==None).first_or_404()
    if not os.path.isfile(v.file_path): abort(404)
    return send_file(v.file_path,as_attachment=False)
