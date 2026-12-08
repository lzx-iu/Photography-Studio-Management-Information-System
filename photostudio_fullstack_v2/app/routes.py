import os, uuid, hashlib, json
from datetime import datetime
from functools import wraps
from flask import Blueprint, render_template, request, redirect, url_for, session, flash, abort, current_app, send_file, jsonify
from werkzeug.utils import secure_filename
from werkzeug.security import generate_password_hash, check_password_hash
from app import db
from app.models import User,Store,Package,Order,Payment,Photo,PhotoVersion,SelectionList,SelectionItem,Annotation,AddonRequest,DeliveryBatch,DeliveryItem,ActivityLog

bp=Blueprint('main',__name__)
ROLES={'customer':'客户','service':'客服','admin':'管理员','retoucher':'修图师','photographer':'摄影师'}
ALLOWED={'jpg','jpeg','png','webp','tif','tiff','raw','dng','cr2','nef','arw'}

def me(): return db.session.get(User,session.get('uid')) if session.get('uid') else None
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
def log(action,order=None,detail=''):
    db.session.add(ActivityLog(order_id=order.id if order else None,actor_id=me().id,action=action,detail=detail))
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
def inject(): return {'current_user':me(),'role_names':ROLES}
@bp.route('/')
@login_required
def home():
    return render_template('dashboard.html',orders=visible_orders(),packages=Package.query.filter_by(store_id=me().store_id).all(),payments=Payment.query.join(Order).filter(Order.store_id==me().store_id).all(),photos=Photo.query.join(Order).filter(Order.store_id==me().store_id),annotations=Annotation.query.join(Order).filter(Order.store_id==me().store_id),logs=ActivityLog.query.join(Order, ActivityLog.order_id==Order.id).filter(Order.store_id==me().store_id).order_by(ActivityLog.created_at.desc()).limit(100).all(),users=User.query.filter_by(store_id=me().store_id).all())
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
def logout(): session.clear(); return redirect(url_for('main.login'))

@bp.route('/packages/create',methods=['POST'])
@roles('admin')
def package_create():
    p=Package(store_id=me().store_id,name=request.form['name'].strip(),price=int(request.form['price']),retouch_quota=int(request.form['quota']),raw_included=request.form.get('raw')=='1')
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
    o=Order(code='LS'+datetime.now().strftime('%y%m%d%H%M%S')+uuid.uuid4().hex[:4].upper(),store_id=me().store_id,customer_id=customer.id,package_id=p.id,package_name=p.name,package_price=p.price,retouch_quota=p.retouch_quota,raw_included=p.raw_included,appointment_at=ap,customer_service_id=assigned('service_id','service'),photographer_id=assigned('photographer_id','photographer'),retoucher_id=assigned('retoucher_id','retoucher'))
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
    return render_template('order.html',o=o,photos=photos,versions=versions,payments=payments,selections=selections,annotations=annotations,addons=addons,batches=batches,batch_items=batch_items,quota=quota(o),staff=User.query.filter_by(store_id=me().store_id).all(),selected_ids=[x.photo_id for x in SelectionItem.query.filter_by(selection_id=selections[0].id).all()] if selections else [])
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
    db.session.commit(); return redirect(url_for('main.order_detail',oid=oid))
@bp.route('/orders/<int:oid>/stage/shoot',methods=['POST'])
@roles('admin')
def shoot_stage(oid):
    o=get_order(oid)
    if not paid(o,1): flash('拦截：第一笔款项未到账，不能进入拍摄。','danger'); return redirect(url_for('main.order_detail',oid=oid))
    o.stage='拍摄中'; log('进入拍摄阶段',o); db.session.commit(); return redirect(url_for('main.order_detail',oid=oid))
@bp.route('/orders/<int:oid>/album-password',methods=['POST'])
@roles('admin','photographer')
def album_password(oid):
    o=get_order(oid)
    if o.closed: abort(410)
    pwd=request.form.get('password','')
    if len(pwd)<8: flash('相册密码至少8位。','danger')
    else: o.album_password_hash=generate_password_hash(pwd); o.album_password_used=False; log('相册密码设置',o,'设置/重置相册口令（不记录明文）'); db.session.commit(); flash('相册密码已安全保存哈希。','success')
    return redirect(url_for('main.order_detail',oid=oid))
@bp.route('/orders/<int:oid>/album-unlock',methods=['POST'])
@roles('customer')
def album_unlock(oid):
    o=get_order(oid)
    if not paid(o,2): flash('第二笔款项未到账，不能确认收片或选片。','danger')
    elif not o.album_password_hash or not check_password_hash(o.album_password_hash,request.form.get('password','')): flash('相册密码错误。','danger')
    else: session[f'album:{o.id}']=True; o.album_password_used=True; log('客户相册验证',o,'验证成功'); db.session.commit(); flash('相册验证成功。','success')
    return redirect(url_for('main.order_detail',oid=oid))

def require_album(o):
    if me().role=='customer' and not session.get(f'album:{o.id}'): abort(403,description='请先通过本订单相册密码验证')
@bp.route('/orders/<int:oid>/upload',methods=['POST'])
@roles('photographer','retoucher','admin')
def upload_photo(oid):
    o=get_order(oid)
    if o.closed: abort(410)
    require_album(o)
    f=request.files.get('file'); code=request.form.get('code','').strip() or 'IMG-'+uuid.uuid4().hex[:8].upper(); kind=request.form.get('kind','sample')
    if not f or not f.filename: abort(400)
    ext=f.filename.rsplit('.',1)[-1].lower() if '.' in f.filename else ''
    if ext not in ALLOWED: flash('不支持的文件格式。','danger'); return redirect(url_for('main.order_detail',oid=oid))
    if kind not in ('original','sample','retouch','revision'): abort(400)
    folder=os.path.join(current_app.config['UPLOAD_FOLDER'],str(o.id)); os.makedirs(folder,exist_ok=True)
    data=f.read(); digest=hashlib.sha256(data).hexdigest(); f.seek(0)
    photo=Photo.query.filter_by(order_id=o.id,code=code,deleted_at=None).first()
    if not photo: photo=Photo(order_id=o.id,code=code); db.session.add(photo); db.session.flush()
    vno=(db.session.query(db.func.max(PhotoVersion.version_no)).filter_by(photo_id=photo.id).scalar() or 0)+1
    name=f'{photo.id}_{vno}_{uuid.uuid4().hex}.{ext}'; path=os.path.join(folder,name); f.save(path)
    ver=PhotoVersion(photo_id=photo.id,version_no=vno,kind=kind,file_path=path,sha256=digest,uploaded_by=me().id); db.session.add(ver)
    if kind=='original' and not photo.original_path: photo.original_path=path; photo.sha256=digest
    if kind=='sample': o.stage='样片已发布'
    log('照片版本上传',o,f'{code} V{vno} {kind} SHA256:{digest}'); db.session.commit(); flash(f'上传成功：{code} V{vno}','success'); return redirect(url_for('main.order_detail',oid=oid))
@bp.route('/orders/<int:oid>/upload-batch',methods=['POST'])
@roles('photographer','retoucher','admin')
def upload_batch(oid):
    o=get_order(oid)
    if o.closed: abort(410)
    files=request.files.getlist('files')
    kind=request.form.get('kind','sample')
    if kind not in ('original','sample','retouch','revision'): abort(400)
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
            if kind=='original' and not photo.original_path: photo.original_path=path; photo.sha256=digest
            if kind=='sample': o.stage='样片已发布'
            log('批量照片上传',o,f'{code} V{vno} {kind} SHA256:{digest}'); success.append(f.filename)
        except Exception:
            failed.append(f.filename+'（上传失败）')
    db.session.commit()
    flash(f'批量上传完成：成功 {len(success)} 张，失败 {len(failed)} 张。','success' if not failed else 'warning')
    if failed: flash('失败文件：'+'；'.join(failed),'danger')
    return redirect(url_for('main.order_detail',oid=oid))

@bp.route('/orders/<int:oid>/raw/<int:pid>')
@roles('customer')
def raw_download(oid,pid):
    o=get_order(oid); require_album(o)
    if o.closed or not paid(o,2) or not o.raw_included: abort(403,description='原片下载条件不满足')
    p=Photo.query.filter_by(id=pid,order_id=o.id,deleted_at=None).first_or_404()
    if not p.original_path or not os.path.isfile(p.original_path): abort(404)
    return send_file(p.original_path,as_attachment=True)
@bp.route('/orders/<int:oid>/selection',methods=['POST'])
@roles('customer')
def submit_selection(oid):
    o=get_order(oid); require_album(o)
    if not paid(o,2) or o.stage not in ('样片已发布','选片中','待精修'): abort(403,description='第二笔到账且样片发布后才能选片')
    if o.selection_locked: abort(409,description='选片清单已锁定，请联系管理员')
    ids=list(dict.fromkeys(int(x) for x in request.form.getlist('photo_ids')))
    valid={p.id for p in live_photos(o)}
    if any(x not in valid for x in ids): abort(400)
    if len(ids)>quota(o): flash(f'选片超额：当前额度{quota(o)}张。','danger'); return redirect(url_for('main.order_detail',oid=oid))
    rev=(db.session.query(db.func.max(SelectionList.revision)).filter_by(order_id=o.id).scalar() or 0)+1
    sl=SelectionList(order_id=o.id,revision=rev,created_by=me().id,status='locked'); db.session.add(sl); db.session.flush()
    for pid in ids: db.session.add(SelectionItem(selection_id=sl.id,photo_id=pid))
    o.selection_locked=True; o.stage='待精修'; log('选片清单锁定',o,f'清单R{rev}，{len(ids)}张'); db.session.commit(); return redirect(url_for('main.order_detail',oid=oid))
@bp.route('/orders/<int:oid>/selection/reopen',methods=['POST'])
@roles('admin')
def reopen_selection(oid):
    o=get_order(oid); reason=request.form.get('reason','').strip()
    if not o.selection_locked or len(reason)<4: flash('清单未锁定或重开原因过短。','danger'); return redirect(url_for('main.order_detail',oid=oid))
    old=SelectionList.query.filter_by(order_id=o.id,status='locked').order_by(SelectionList.revision.desc()).first()
    if old: old.status='reopened'; old.reason=reason
    o.selection_locked=False; log('选片清单重开',o,reason); db.session.commit(); return redirect(url_for('main.order_detail',oid=oid))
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
    db.session.add(Annotation(order_id=o.id,photo_id=p.id,version_id=v.id,kind=request.form.get('kind','text'),body=body,x=float(x) if x else None,y=float(y) if y else None,geometry=request.form.get('geometry'),created_by=me().id))
    log('照片批注',o,f'{p.code} V{v.version_no} {body}'); db.session.commit(); return redirect(url_for('main.order_detail',oid=oid))
@bp.route('/annotations/<int:aid>/status',methods=['POST'])
@roles('retoucher','admin')
def annotation_status(aid):
    a=Annotation.query.get_or_404(aid); o=get_order(a.order_id)
    if o.closed: abort(410)
    a.status=request.form.get('status','done')
    if a.status not in ('pending','done'): abort(400)
    log('批注处理状态',o,f'批注#{aid} -> {a.status}'); db.session.commit(); return redirect(url_for('main.order_detail',oid=o.id))
@bp.route('/orders/<int:oid>/delivery',methods=['POST'])
@roles('admin')
def delivery_confirm(oid):
    o=get_order(oid)
    if not o.selection_locked:
        flash('选片清单尚未锁定，不能生成最终交付清单。','danger'); return redirect(url_for('main.order_detail',oid=oid))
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
    b=DeliveryBatch(order_id=o.id,batch_no=bn,confirmed_by=me().id); db.session.add(b); db.session.flush()
    for v in selected: db.session.add(DeliveryItem(batch_id=b.id,photo_id=v.photo_id,version_id=v.id))
    log('最终交付批次确认',o,f'批次{bn}，锁定版本ID：'+','.join(str(v.id) for v in selected)); db.session.commit(); return redirect(url_for('main.order_detail',oid=oid))
@bp.route('/orders/<int:oid>/download/<int:vid>')
@roles('customer')
def final_download(oid,vid):
    o=get_order(oid); require_album(o)
    if o.closed or not paid(o,3): abort(403,description='尾款未到账或订单已结单')
    allowed_ids=db.session.query(DeliveryItem.version_id).join(DeliveryBatch).filter(DeliveryBatch.order_id==o.id).all()
    if vid not in {x[0] for x in allowed_ids}: abort(403)
    v=PhotoVersion.query.join(Photo).filter(PhotoVersion.id==vid,Photo.order_id==o.id,Photo.deleted_at==None).first_or_404()
    if not os.path.isfile(v.file_path): abort(404)
    return send_file(v.file_path,as_attachment=True)
@bp.route('/orders/<int:oid>/close',methods=['POST'])
@roles('admin')
def close_order(oid):
    o=get_order(oid)
    if not paid(o,3) or not DeliveryBatch.query.filter_by(order_id=o.id).first(): flash('需尾款到账并确认交付清单后才能结单。','danger'); return redirect(url_for('main.order_detail',oid=oid))
    import shutil
    folder=os.path.join(current_app.config['UPLOAD_FOLDER'],str(o.id))
    if os.path.isdir(folder): shutil.rmtree(folder)
    for p in live_photos(o): p.deleted_at=datetime.utcnow(); p.original_path=None
    o.album_password_hash=None; o.closed=True; o.stage='已结单'; log('订单结单',o,'照片文件已删除；业务索引、版本记录、清单、款项及日志保留'); db.session.commit(); session.pop(f'album:{o.id}',None)
    return redirect(url_for('main.order_detail',oid=oid))
@bp.route('/orders/<int:oid>/logs')
@login_required
def order_logs(oid):
    o=get_order(oid); rows=ActivityLog.query.filter_by(order_id=o.id).order_by(ActivityLog.created_at.desc()).all()
    if me().role=='customer': rows=[r for r in rows if r.action not in ('到账确认','人员分配','选片清单重开','订单结单')]
    return jsonify([{'time':r.created_at.isoformat(),'actor':db.session.get(User,r.actor_id).display_name,'action':r.action,'detail':r.detail} for r in rows])

@bp.route('/orders/<int:oid>/preview/<int:vid>')
@login_required
def preview(oid,vid):
    o=get_order(oid); require_album(o)
    if o.closed: abort(404)
    if me().role=='customer' and not paid(o,2): abort(403)
    v=PhotoVersion.query.join(Photo).filter(PhotoVersion.id==vid,Photo.order_id==o.id,Photo.deleted_at==None).first_or_404()
    if not os.path.isfile(v.file_path): abort(404)
    return send_file(v.file_path,as_attachment=False)
