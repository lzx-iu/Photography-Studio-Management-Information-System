package cn.edu.hdu.photostudio.controller;

import cn.edu.hdu.photostudio.mapper.DeliveryMapper;
import cn.edu.hdu.photostudio.mapper.OrderMapper;
import cn.edu.hdu.photostudio.mapper.PhotoMapper;
import cn.edu.hdu.photostudio.mapper.PhotoVersionMapper;
import cn.edu.hdu.photostudio.mapper.ReviewMapper;
import cn.edu.hdu.photostudio.mapper.SelectionMapper;
import cn.edu.hdu.photostudio.pojo.AddonRequest;
import cn.edu.hdu.photostudio.pojo.Annotation;
import cn.edu.hdu.photostudio.pojo.CustomerAcceptance;
import cn.edu.hdu.photostudio.pojo.DeliveryBatch;
import cn.edu.hdu.photostudio.pojo.DeliveryItem;
import cn.edu.hdu.photostudio.pojo.Order;
import cn.edu.hdu.photostudio.pojo.Photo;
import cn.edu.hdu.photostudio.pojo.PhotoVersion;
import cn.edu.hdu.photostudio.pojo.RevisionRequest;
import cn.edu.hdu.photostudio.pojo.SelectionItem;
import cn.edu.hdu.photostudio.pojo.SelectionList;
import cn.edu.hdu.photostudio.pojo.User;
import cn.edu.hdu.photostudio.service.Support;
import cn.edu.hdu.photostudio.util.Roles;
import cn.edu.hdu.photostudio.util.SessionUtil;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 样片选片、客户验收、批注、返修、加购、最终交付
 * 对应原 Flask 的 submit_selection / customer_accept / reopen_selection / addon_request / addon_confirm /
 * annotation_add / annotation_status / revision_request / revision_status / delivery_confirm
 */
@Controller
public class WorkflowController {

    private final Support support;
    private final OrderMapper orderMapper;
    private final PhotoMapper photoMapper;
    private final PhotoVersionMapper versionMapper;
    private final SelectionMapper selectionMapper;
    private final ReviewMapper reviewMapper;
    private final DeliveryMapper deliveryMapper;

    public WorkflowController(Support support, OrderMapper orderMapper, PhotoMapper photoMapper,
                              PhotoVersionMapper versionMapper, SelectionMapper selectionMapper,
                              ReviewMapper reviewMapper, DeliveryMapper deliveryMapper) {
        this.support = support;
        this.orderMapper = orderMapper;
        this.photoMapper = photoMapper;
        this.versionMapper = versionMapper;
        this.selectionMapper = selectionMapper;
        this.reviewMapper = reviewMapper;
        this.deliveryMapper = deliveryMapper;
    }

    // ------------------------------------------------------------------ 选片

    @PostMapping("/orders/{oid}/selection")
    @Roles({"customer"})
    @Transactional
    public String submitSelection(@PathVariable Integer oid,
                                  @RequestParam(name = "photo_ids", required = false) List<Integer> photoIds,
                                  HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        requireAlbum(session, o);
        if (!support.paid(o, 2)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "请先完成第二笔款项支付，到账后即可预览样片并选片。");
        }
        if (Boolean.TRUE.equals(o.getClosed())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "订单已归档，不能修改选片；已交付照片仍可下载");
        }
        if (versionMapper.countByOrderAndKinds(o.getId(), List.of("sample")) == 0) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "摄影师尚未发布样片，暂不能选片");
        }

        Set<Integer> ids = new LinkedHashSet<>(photoIds == null ? List.of() : photoIds);
        Set<Integer> valid = new HashSet<>();
        for (Photo p : support.livePhotos(o)) {
            valid.add(p.getId());
        }
        for (Integer id : ids) {
            if (!valid.contains(id)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
        }

        SelectionList current = selectionMapper.findLatest(o.getId());
        Set<Integer> existing = new HashSet<>();
        if (current != null) {
            for (SelectionItem it : selectionMapper.listItems(current.getId())) {
                existing.add(it.getPhotoId());
            }
        }
        int quota = support.quota(o);
        Set<Integer> cumulative = new HashSet<>();
        if (Boolean.TRUE.equals(o.getSelectionLocked())) {
            cumulative.addAll(existing);
            cumulative.addAll(ids);
        } else {
            cumulative.addAll(ids);
        }

        if (cumulative.size() > quota) {
            SessionUtil.flash(session, "danger", "累计选片超额：当前额度 " + quota + " 张，已选 " + existing.size() + " 张。");
            return "redirect:/orders/" + oid;
        }
        if (cumulative.isEmpty()) {
            SessionUtil.flash(session, "warning", "请至少选择一张照片后再提交。");
            return "redirect:/orders/" + oid;
        }

        int rev = (selectionMapper.maxRevision(o.getId()) == null ? 0 : selectionMapper.maxRevision(o.getId())) + 1;
        if (current != null) {
            selectionMapper.updateStatus(current.getId(), "superseded", current.getReason());
        }
        SelectionList sl = new SelectionList();
        sl.setOrderId(o.getId());
        sl.setRevision(rev);
        sl.setCreatedBy(u.getId());
        sl.setStatus("locked");
        sl.setReason("累计选片快照；本次变更后共 " + cumulative.size() + " 张");
        sl.setCreatedAt(LocalDateTime.now());
        selectionMapper.insertList(sl);

        List<Integer> sorted = new ArrayList<>(cumulative);
        java.util.Collections.sort(sorted);
        for (Integer pid : sorted) {
            selectionMapper.insertItem(sl.getId(), pid);
        }

        orderMapper.updateSelectionLockedAndStage(o.getId(), true, "待精修");

        CustomerAcceptance acceptance = reviewMapper.findAcceptance(o.getId());
        if (acceptance != null) {
            reviewMapper.updateAcceptance(o.getId(), "pending", null, null);
        }
        support.log(u, o, "选片累计提交",
                "清单R" + rev + "，累计" + cumulative.size() + "张，本次变更后共" + cumulative.size() + "张");
        SessionUtil.flash(session, "success",
                "提交成功：当前累计选片 " + cumulative.size() + " 张，还可选择 " + (quota - cumulative.size()) + " 张。");
        return "redirect:/orders/" + oid;
    }

    @PostMapping("/orders/{oid}/selection/reopen")
    @Roles({"admin"})
    public String reopenSelection(@PathVariable Integer oid,
                                  @RequestParam(defaultValue = "") String reason,
                                  HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        String r = reason.trim();
        if (!Boolean.TRUE.equals(o.getSelectionLocked()) || r.length() < 4) {
            SessionUtil.flash(session, "danger", "清单未锁定或重开原因过短。");
            return "redirect:/orders/" + oid;
        }
        SelectionList old = selectionMapper.findLatestLocked(o.getId());
        if (old != null) {
            selectionMapper.updateStatus(old.getId(), "reopened", r);
        }
        orderMapper.updateSelectionLocked(o.getId(), false);
        support.log(u, o, "选片清单重开", r);
        return "redirect:/orders/" + oid;
    }

    // ------------------------------------------------------------------ 客户验收

    @PostMapping("/orders/{oid}/accept")
    @Roles({"customer"})
    public String customerAccept(@PathVariable Integer oid, HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        requireAlbum(session, o);
        if (Boolean.TRUE.equals(o.getClosed())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (versionMapper.countByOrderAndKinds(o.getId(), List.of("retouch", "revision")) == 0) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "尚无可供验收的精修版本");
        }
        SelectionList active = selectionMapper.findLatestLocked(o.getId());
        Set<Integer> selectedIds = new HashSet<>();
        if (active != null) {
            for (SelectionItem it : selectionMapper.listItems(active.getId())) {
                selectedIds.add(it.getPhotoId());
            }
        }
        Set<Integer> readyIds = new HashSet<>(versionMapper.photoIdsWithKind(o.getId(), List.of("retouch", "revision")));
        if (selectedIds.isEmpty() || !readyIds.containsAll(selectedIds)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仍有已选照片尚未上传精修版本，暂不能验收");
        }
        if (reviewMapper.countRevisionsNotDone(o.getId()) > 0) {
            SessionUtil.flash(session, "warning", "仍有返修申请未完成，请完成返修后再验收。");
            return "redirect:/orders/" + oid;
        }

        CustomerAcceptance a = reviewMapper.findAcceptance(o.getId());
        if (a == null) {
            a = new CustomerAcceptance();
            a.setOrderId(o.getId());
            a.setStatus("accepted");
            a.setAcceptedBy(u.getId());
            a.setAcceptedAt(LocalDateTime.now());
            reviewMapper.insertAcceptance(a);
        } else {
            reviewMapper.updateAcceptance(o.getId(), "accepted", u.getId(), LocalDateTime.now());
        }
        support.log(u, o, "客户确认精修验收", "客户明确确认当前已上传的精修/返修版本；该操作与尾款支付相互独立");
        SessionUtil.flash(session, "success", "验收确认已记录。尾款支付仍单独处理。");
        return "redirect:/orders/" + oid;
    }

    // ------------------------------------------------------------------ 加购

    @PostMapping("/orders/{oid}/addon")
    @Roles({"customer"})
    public String addonRequest(@PathVariable Integer oid,
                               @RequestParam(defaultValue = "0") Integer count,
                               @RequestParam(defaultValue = "") String note,
                               HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        if (count < 1 || count > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        AddonRequest a = new AddonRequest();
        a.setOrderId(o.getId());
        a.setRequestedCount(count);
        a.setNote(note);
        a.setStatus("pending");
        a.setCreatedAt(LocalDateTime.now());
        deliveryMapper.insertAddon(a);
        support.log(u, o, "加购申请", "申请增加" + count + "张");
        return "redirect:/orders/" + oid;
    }

    @PostMapping("/addons/{aid}/confirm")
    @Roles({"service"})
    public String addonConfirm(@PathVariable Integer aid, HttpSession session) {
        User u = support.me(session);
        AddonRequest a = deliveryMapper.findAddon(aid);
        if (a == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        Order o = support.requireOrder(a.getOrderId(), u);
        if (!"pending".equals(a.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        deliveryMapper.confirmAddon(a.getId(), u.getId());
        support.log(u, o, "加购确认", "新增精修额度" + a.getRequestedCount());
        return "redirect:/orders/" + o.getId();
    }

    // ------------------------------------------------------------------ 批注

    @PostMapping("/orders/{oid}/annotation")
    @Roles({"customer"})
    public String annotationAdd(@PathVariable Integer oid,
                                @RequestParam Integer photo_id,
                                @RequestParam Integer version_id,
                                @RequestParam(required = false) String x,
                                @RequestParam(required = false) String y,
                                @RequestParam(defaultValue = "") String body,
                                @RequestParam(required = false) String geometry,
                                HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        if (Boolean.TRUE.equals(o.getClosed())) {
            throw new ResponseStatusException(HttpStatus.GONE);
        }
        requireAlbum(session, o);

        Photo p = photoMapper.findById(photo_id);
        if (p == null || !p.getOrderId().equals(o.getId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        PhotoVersion v = versionMapper.findById(version_id);
        if (v == null || !v.getPhotoId().equals(p.getId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }

        String text = body == null ? "" : body.trim();
        if (text.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        boolean hasX = x != null && !x.isBlank();
        boolean hasY = y != null && !y.isBlank();
        if (hasX != hasY) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "点位批注必须同时提供 X 和 Y 坐标");
        }
        Double xf = null;
        Double yf = null;
        try {
            if (hasX) {
                xf = Double.valueOf(x);
                yf = Double.valueOf(y);
            }
        } catch (NumberFormatException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (xf != null && !(xf >= 0 && xf <= 1 && yf >= 0 && yf <= 1)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "点位坐标必须为 0 到 1 的归一化比例");
        }

        Annotation an = new Annotation();
        an.setOrderId(o.getId());
        an.setPhotoId(p.getId());
        an.setVersionId(v.getId());
        an.setKind(xf != null ? "point" : "text");
        an.setBody(text);
        an.setX(xf);
        an.setY(yf);
        an.setGeometry(geometry);
        an.setStatus("pending");
        an.setCreatedBy(u.getId());
        an.setCreatedAt(LocalDateTime.now());
        reviewMapper.insertAnnotation(an);
        support.log(u, o, "照片批注", p.getCode() + " V" + v.getVersionNo() + " " + text);
        return "redirect:/orders/" + oid;
    }

    @PostMapping("/annotations/{aid}/status")
    @Roles({"retoucher", "admin"})
    public String annotationStatus(@PathVariable Integer aid,
                                   @RequestParam(defaultValue = "done") String status,
                                   HttpSession session) {
        User u = support.me(session);
        Annotation a = reviewMapper.findAnnotation(aid);
        if (a == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        Order o = support.requireOrder(a.getOrderId(), u);
        if (Boolean.TRUE.equals(o.getClosed())) {
            throw new ResponseStatusException(HttpStatus.GONE);
        }
        if (!List.of("pending", "done").contains(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        reviewMapper.updateAnnotationStatus(a.getId(), status);
        support.log(u, o, "批注处理状态", "批注#" + aid + " -> " + status);
        return "redirect:/orders/" + o.getId();
    }

    // ------------------------------------------------------------------ 返修

    @PostMapping("/orders/{oid}/revision-request")
    @Roles({"customer"})
    public String revisionRequest(@PathVariable Integer oid,
                                  @RequestParam(defaultValue = "0") Integer photo_id,
                                  @RequestParam(defaultValue = "0") Integer version_id,
                                  @RequestParam(defaultValue = "") String body,
                                  HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        boolean wasArchived = Boolean.TRUE.equals(o.getClosed());
        if (!wasArchived) {
            requireAlbum(session, o);
        }
        if (!Boolean.TRUE.equals(o.getSelectionLocked())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        Photo photo = photoMapper.findById(photo_id);
        if (photo == null || !photo.getOrderId().equals(o.getId()) || photo.getDeletedAt() != null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        PhotoVersion version = versionMapper.findById(version_id);
        if (version == null || !version.getPhotoId().equals(photo.getId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        String text = body.trim();
        if (!List.of("retouch", "revision").contains(version.getKind()) || text.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (wasArchived && deliveryMapper.countVersionInConfirmedBatch(o.getId(), version.getId()) == 0) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "归档订单仅可针对已交付版本申请售后返修");
        }

        RevisionRequest r = new RevisionRequest();
        r.setOrderId(o.getId());
        r.setPhotoId(photo.getId());
        r.setVersionId(version.getId());
        r.setCustomerId(u.getId());
        r.setBody(text);
        r.setStatus("pending");
        r.setCreatedAt(LocalDateTime.now());
        reviewMapper.insertRevision(r);

        CustomerAcceptance a = reviewMapper.findAcceptance(o.getId());
        if (a != null) {
            reviewMapper.updateAcceptance(o.getId(), "pending", null, null);
        }
        if (wasArchived) {
            orderMapper.updateClosed(o.getId(), false, "售后返修中");
        }
        support.log(u, o, "提交返修申请", photo.getCode() + " V" + version.getVersionNo() + "，申请关联指定版本");
        SessionUtil.flash(session, "success", "返修申请已提交，客服/修图师将按流程跟进。");
        return "redirect:/orders/" + oid;
    }

    @PostMapping("/revision-requests/{rid}/status")
    @Roles({"retoucher", "admin"})
    public String revisionStatus(@PathVariable Integer rid,
                                 @RequestParam String status,
                                 HttpSession session) {
        User u = support.me(session);
        RevisionRequest r = reviewMapper.findRevision(rid);
        if (r == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        Order o = support.requireOrder(r.getOrderId(), u);
        if (Boolean.TRUE.equals(o.getClosed())) {
            throw new ResponseStatusException(HttpStatus.GONE);
        }
        if (!List.of("pending", "processing", "done").contains(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if ("done".equals(status)) {
            int revised = versionMapper.countRevisionFrom(r.getPhotoId(), r.getVersionId());
            if (revised == 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "请先上传以本次返修指定版本为来源的新返修版本，再标记完成");
            }
        }
        reviewMapper.updateRevisionStatus(r.getId(), status);
        support.log(u, o, "更新返修申请状态", "返修申请#" + r.getId() + " -> " + status);
        return "redirect:/orders/" + o.getId();
    }

    // ------------------------------------------------------------------ 最终交付

    @PostMapping("/orders/{oid}/delivery")
    @Roles({"admin"})
    @Transactional
    public String deliveryConfirm(@PathVariable Integer oid,
                                  @RequestParam(name = "version_ids", required = false) List<Integer> versionIds,
                                  HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        if (!Boolean.TRUE.equals(o.getSelectionLocked())) {
            SessionUtil.flash(session, "danger", "选片清单尚未锁定，不能生成最终交付清单。");
            return "redirect:/orders/" + oid;
        }
        if (reviewMapper.countRevisionsNotDone(o.getId()) > 0) {
            SessionUtil.flash(session, "danger", "仍有未完成的返修申请，暂不能确认最终交付。");
            return "redirect:/orders/" + oid;
        }
        CustomerAcceptance acceptance = reviewMapper.findAcceptance(o.getId());
        if (acceptance == null || !"accepted".equals(acceptance.getStatus())) {
            SessionUtil.flash(session, "warning", "客户尚未明确确认精修验收，不能锁定最終交付。尾款到账不代替验收。");
            return "redirect:/orders/" + oid;
        }

        List<PhotoVersion> selected = new ArrayList<>();
        for (Integer raw : (versionIds == null ? List.<Integer>of() : versionIds)) {
            PhotoVersion v = versionMapper.findById(raw);
            if (v == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
            Photo p = photoMapper.findById(v.getPhotoId());
            if (p == null || !p.getOrderId().equals(o.getId()) || p.getDeletedAt() != null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
            if (!List.of("retouch", "revision").contains(v.getKind())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
            selected.add(v);
        }
        if (selected.isEmpty()) {
            SessionUtil.flash(session, "danger", "请选择至少一个精修/返修版本。");
            return "redirect:/orders/" + oid;
        }
        Set<Integer> photoIds = new HashSet<>();
        for (PhotoVersion v : selected) {
            if (!photoIds.add(v.getPhotoId())) {
                SessionUtil.flash(session, "danger", "同一照片在一个交付批次中只能指定一个版本。");
                return "redirect:/orders/" + oid;
            }
        }

        SelectionList locked = selectionMapper.findLatestLocked(o.getId());
        Set<Integer> selectedPhotoIds = new HashSet<>();
        if (locked != null) {
            for (SelectionItem it : selectionMapper.listItems(locked.getId())) {
                selectedPhotoIds.add(it.getPhotoId());
            }
        }
        if (!photoIds.equals(selectedPhotoIds)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "最终交付必须为当前锁定选片清单中的每张照片指定且仅指定一个版本");
        }

        Integer maxNo = deliveryMapper.maxBatchNo(o.getId());
        int bn = (maxNo == null ? 0 : maxNo) + 1;
        DeliveryBatch b = new DeliveryBatch();
        b.setOrderId(o.getId());
        b.setBatchNo(bn);
        b.setStatus("confirmed");
        b.setConfirmedBy(u.getId());
        b.setCreatedAt(LocalDateTime.now());
        deliveryMapper.insertBatch(b);
        orderMapper.updateStage(o.getId(), "待交付/已确认交付");

        StringBuilder ids = new StringBuilder();
        for (PhotoVersion v : selected) {
            DeliveryItem item = new DeliveryItem();
            item.setBatchId(b.getId());
            item.setPhotoId(v.getPhotoId());
            item.setVersionId(v.getId());
            deliveryMapper.insertItem(item);
            ids.append(v.getId()).append(",");
        }
        support.log(u, o, "最终交付批次确认", "批次" + bn + "，锁定版本ID：" + ids.substring(0, ids.length() - 1));
        return "redirect:/orders/" + oid;
    }

    // ------------------------------------------------------------------ 工具方法

    private void requireAlbum(HttpSession session, Order o) {
        User u = support.me(session);
        if ("customer".equals(u.getRole()) && !SessionUtil.albumUnlocked(session, o.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }
}
