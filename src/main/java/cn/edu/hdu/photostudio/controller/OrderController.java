package cn.edu.hdu.photostudio.controller;

import cn.edu.hdu.photostudio.mapper.DeliveryMapper;
import cn.edu.hdu.photostudio.mapper.LogMapper;
import cn.edu.hdu.photostudio.mapper.OrderMapper;
import cn.edu.hdu.photostudio.mapper.PackageMapper;
import cn.edu.hdu.photostudio.mapper.PaymentMapper;
import cn.edu.hdu.photostudio.mapper.PhotoMapper;
import cn.edu.hdu.photostudio.mapper.PhotoVersionMapper;
import cn.edu.hdu.photostudio.mapper.ReviewMapper;
import cn.edu.hdu.photostudio.mapper.SelectionMapper;
import cn.edu.hdu.photostudio.mapper.UserMapper;
import cn.edu.hdu.photostudio.pojo.ActivityLog;
import cn.edu.hdu.photostudio.pojo.AddonRequest;
import cn.edu.hdu.photostudio.pojo.CustomerAcceptance;
import cn.edu.hdu.photostudio.pojo.DeliveryBatch;
import cn.edu.hdu.photostudio.pojo.DeliveryItem;
import cn.edu.hdu.photostudio.pojo.Message;
import cn.edu.hdu.photostudio.pojo.Order;
import cn.edu.hdu.photostudio.pojo.Package;
import cn.edu.hdu.photostudio.pojo.Payment;
import cn.edu.hdu.photostudio.pojo.Photo;
import cn.edu.hdu.photostudio.pojo.PhotoVersion;
import cn.edu.hdu.photostudio.pojo.RevisionRequest;
import cn.edu.hdu.photostudio.pojo.SelectionItem;
import cn.edu.hdu.photostudio.pojo.SelectionList;
import cn.edu.hdu.photostudio.pojo.User;
import cn.edu.hdu.photostudio.service.Support;
import cn.edu.hdu.photostudio.util.Passwords;
import cn.edu.hdu.photostudio.util.Roles;
import cn.edu.hdu.photostudio.util.SessionUtil;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 订单主流程：创建、详情、人员分配、三笔款项、阶段推进、相册密码、预约、归档、套餐管理
 * 对应原 Flask 的 order_create / order_detail / assign / confirm_payment / shoot_stage / album_* /
 * appointment_* / close_order / order_logs / package_create / package_toggle
 */
@Controller
public class OrderController {

    private final Support support;
    private final OrderMapper orderMapper;
    private final PaymentMapper paymentMapper;
    private final PackageMapper packageMapper;
    private final PhotoMapper photoMapper;
    private final PhotoVersionMapper versionMapper;
    private final SelectionMapper selectionMapper;
    private final ReviewMapper reviewMapper;
    private final DeliveryMapper deliveryMapper;
    private final LogMapper logMapper;
    private final UserMapper userMapper;

    public OrderController(Support support, OrderMapper orderMapper, PaymentMapper paymentMapper,
                           PackageMapper packageMapper, PhotoMapper photoMapper, PhotoVersionMapper versionMapper,
                           SelectionMapper selectionMapper, ReviewMapper reviewMapper, DeliveryMapper deliveryMapper,
                           LogMapper logMapper, UserMapper userMapper) {
        this.support = support;
        this.orderMapper = orderMapper;
        this.paymentMapper = paymentMapper;
        this.packageMapper = packageMapper;
        this.photoMapper = photoMapper;
        this.versionMapper = versionMapper;
        this.selectionMapper = selectionMapper;
        this.reviewMapper = reviewMapper;
        this.deliveryMapper = deliveryMapper;
        this.logMapper = logMapper;
        this.userMapper = userMapper;
    }

    // ------------------------------------------------------------------ 创建订单

    @PostMapping("/orders/create")
    @Roles({"customer", "admin"})
    @Transactional
    public String create(@RequestParam Integer package_id,
                         @RequestParam(required = false) Integer customer_id,
                         @RequestParam(required = false) String service_id,
                         @RequestParam(required = false) String photographer_id,
                         @RequestParam(required = false) String retoucher_id,
                         @RequestParam(required = false) String appointment_at,
                         HttpSession session) {
        User u = support.me(session);
        Package p = packageMapper.findInStore(package_id, u.getStoreId());
        if (p == null || !Boolean.TRUE.equals(p.getActive())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }

        User customer;
        if ("customer".equals(u.getRole())) {
            customer = u;
        } else {
            if (customer_id == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
            customer = userMapper.findActiveByRole(u.getStoreId(), "customer", customer_id);
            if (customer == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
        }

        LocalDateTime ap = null;
        if (appointment_at != null && !appointment_at.isBlank()) {
            ap = LocalDateTime.parse(appointment_at.trim());
        }

        String albumCode = support.randomAlbumCode();
        Order o = new Order();
        o.setCode("LS" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyMMddHHmmss"))
                + UUID.randomUUID().toString().replace("-", "").substring(0, 4).toUpperCase());
        o.setStoreId(u.getStoreId());
        o.setCustomerId(customer.getId());
        o.setPackageId(p.getId());
        o.setPackageName(p.getName());
        o.setPackagePrice(p.getPrice());
        o.setRetouchQuota(p.getRetouchQuota());
        o.setRawIncluded(true);
        o.setPackageDescription(p.getDescription() == null ? "" : p.getDescription());
        o.setAlbumPasswordHash(Passwords.hash(albumCode));
        o.setAlbumPasswordCode(albumCode);
        o.setAppointmentAt(ap);
        o.setAppointmentStatus("active");
        o.setAppointmentNote("");
        o.setStage("待首款");
        o.setCustomerServiceId(assignedStaff(u, service_id, "service"));
        o.setPhotographerId(assignedStaff(u, photographer_id, "photographer"));
        o.setRetoucherId(assignedStaff(u, retoucher_id, "retoucher"));
        o.setSelectionLocked(false);
        o.setClosed(false);
        o.setAlbumPasswordUsed(false);
        o.setCreatedAt(LocalDateTime.now());
        orderMapper.insert(o);

        // 三笔应收先建立为 0 元待配置，避免擅自按固定比例拆分
        for (int i = 1; i <= 3; i++) {
            Payment pay = new Payment();
            pay.setOrderId(o.getId());
            pay.setSequence(i);
            pay.setAmount(0);
            pay.setStatus("pending");
            paymentMapper.insert(pay);
        }
        support.log(u, o, "创建订单", "套餐权益快照：" + p.getName() + " / 精修" + p.getRetouchQuota()
                + " / 原片" + p.getRawIncluded());
        SessionUtil.flash(session, "success", "订单创建成功，三笔应收款已生成。");
        return "redirect:/orders/" + o.getId();
    }

    private Integer assignedStaff(User me, String rawId, String role) {
        if (rawId == null || rawId.isBlank()) {
            return null;
        }
        User staff = userMapper.findActiveByRole(me.getStoreId(), role, Integer.valueOf(rawId));
        if (staff == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return staff.getId();
    }

    // ------------------------------------------------------------------ 订单详情

    @GetMapping("/orders/{oid}")
    public String detail(@PathVariable Integer oid, HttpSession session, Model model) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);

        List<Photo> photos = support.livePhotos(o);
        Map<Integer, List<PhotoVersion>> versions = new LinkedHashMap<>();
        for (Photo p : photos) {
            versions.put(p.getId(), versionMapper.listByPhoto(p.getId()));
        }
        List<Payment> payments = paymentMapper.listByOrder(o.getId());
        List<SelectionList> selections = selectionMapper.listByOrder(o.getId());
        List<RevisionRequest> revisions = reviewMapper.listRevisions(o.getId());

        SelectionList activeSelection = selections.isEmpty() ? null : selections.get(0);
        List<Integer> selectedIds = new ArrayList<>();
        if (activeSelection != null) {
            for (SelectionItem it : selectionMapper.listItems(activeSelection.getId())) {
                selectedIds.add(it.getPhotoId());
            }
        }

        Map<Integer, List<PhotoVersion>> retouchVersions = new LinkedHashMap<>();
        for (Photo p : photos) {
            List<PhotoVersion> rs = new ArrayList<>();
            for (PhotoVersion v : versions.get(p.getId())) {
                if (List.of("retouch", "revision").contains(v.getKind())) {
                    rs.add(v);
                }
            }
            retouchVersions.put(p.getId(), rs);
        }

        List<DeliveryBatch> batches = deliveryMapper.listBatches(o.getId());
        Map<Integer, List<DeliveryItem>> batchItems = new LinkedHashMap<>();
        for (DeliveryBatch b : batches) {
            batchItems.put(b.getId(), deliveryMapper.listItems(b.getId()));
        }

        boolean hasRetouch = versionMapper.countByOrderAndKinds(o.getId(),
                List.of("retouch", "revision")) > 0;
        boolean secondPaymentPaid = support.paid(o, 2);

        if ("admin".equals(u.getRole()) && o.getAlbumPasswordCode() == null) {
            String code = support.randomAlbumCode();
            orderMapper.updateAlbumPassword(o.getId(), Passwords.hash(code), code, false);
            o.setAlbumPasswordCode(code);
        }

        int pendingRevisions = 0;
        for (RevisionRequest r : revisions) {
            if (!"done".equals(r.getStatus())) {
                pendingRevisions++;
            }
        }

        model.addAttribute("currentUser", u);
        model.addAttribute("roleNames", Support.ROLE_NAMES);
        model.addAttribute("o", o);
        model.addAttribute("pkg", o.getPackageId() == null ? null : packageMapper.findById(o.getPackageId()));
        Map<Integer, String> userNames = new LinkedHashMap<>();
        for (User x : userMapper.listByStore(u.getStoreId())) {
            userNames.put(x.getId(), x.getDisplayName());
        }
        model.addAttribute("userNames", userNames);
        model.addAttribute("retouchVersions", retouchVersions);
        model.addAttribute("photos", photos);
        model.addAttribute("versions", versions);
        model.addAttribute("payments", payments);
        model.addAttribute("selections", selections);
        model.addAttribute("annotations", reviewMapper.listAnnotations(o.getId()));
        model.addAttribute("addons", deliveryMapper.listAddons(o.getId()));
        model.addAttribute("batches", batches);
        model.addAttribute("batchItems", batchItems);
        model.addAttribute("messages", logMapper.listMessages(o.getId()));
        model.addAttribute("revisions", revisions);
        model.addAttribute("pendingRevisionCount", pendingRevisions);
        model.addAttribute("deliveredVersionIds", new HashSet<>(deliveryMapper.listDeliveredVersionIds(o.getId())));
        model.addAttribute("acceptance", reviewMapper.findAcceptance(o.getId()));
        model.addAttribute("hasRetouch", hasRetouch);
        model.addAttribute("selectedIds", selectedIds);
        model.addAttribute("selectedCount", selectedIds.size());
        model.addAttribute("activeSelection", activeSelection);
        model.addAttribute("quota", support.quota(o));
        model.addAttribute("staff", userMapper.listByStore(u.getStoreId()));
        model.addAttribute("staffRolePairs", Support.STAFF_ROLE_PAIRS);
        model.addAttribute("albumPasswordCode", "admin".equals(u.getRole()) ? o.getAlbumPasswordCode() : null);
        model.addAttribute("secondPaymentPaid", secondPaymentPaid);
        model.addAttribute("albumUnlocked", SessionUtil.albumUnlocked(session, o.getId()));
        model.addAttribute("nowYear", LocalDateTime.now().getYear());
        return "order";
    }

    // ------------------------------------------------------------------ 人员分配 / 款项 / 阶段

    @PostMapping("/orders/{oid}/assign")
    @Roles({"admin"})
    public String assign(@PathVariable Integer oid,
                         @RequestParam(required = false) String service_id,
                         @RequestParam(required = false) String photographer_id,
                         @RequestParam(required = false) String retoucher_id,
                         HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);

        Integer sid = staffId(o, service_id, "service");
        Integer pid = staffId(o, photographer_id, "photographer");
        Integer rid = staffId(o, retoucher_id, "retoucher");
        orderMapper.updateAssignments(o.getId(), sid, pid, rid);
        support.log(u, o, "人员分配", "更新订单人员");
        return "redirect:/orders/" + oid;
    }

    private Integer staffId(Order o, String raw, String role) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        User staff = userMapper.findActiveByRole(o.getStoreId(), role, Integer.valueOf(raw));
        if (staff == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return staff.getId();
    }

    @PostMapping("/orders/{oid}/pay/{seq}")
    @Roles({"admin"})
    public String confirmPayment(@PathVariable Integer oid, @PathVariable Integer seq,
                                 @RequestParam(defaultValue = "0") String amount,
                                 @RequestParam(defaultValue = "offline") String channel,
                                 HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        Payment p = paymentMapper.findByOrderAndSequence(o.getId(), seq);
        if (p == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }

        int cents;
        try {
            BigDecimal yuan = new BigDecimal(amount.trim()).setScale(2, java.math.RoundingMode.HALF_UP);
            if (yuan.compareTo(BigDecimal.ZERO) <= 0) {
                throw new NumberFormatException();
            }
            cents = yuan.multiply(BigDecimal.valueOf(100)).intValue();
        } catch (NumberFormatException ex) {
            SessionUtil.flash(session, "danger", "请填写大于 0 的本笔实际到账金额。");
            return "redirect:/orders/" + oid;
        }

        if (!"paid".equals(p.getStatus())) {
            paymentMapper.confirm(p.getId(), cents, channel, u.getId(), LocalDateTime.now());
            support.log(u, o, "到账确认", "第" + seq + "笔 / " + cents + "分 / " + channel);
        }
        return "redirect:/orders/" + oid;
    }

    @PostMapping("/orders/{oid}/stage/shoot")
    @Roles({"admin"})
    public String shootStage(@PathVariable Integer oid, HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        if (!"active".equals(o.getAppointmentStatus())) {
            SessionUtil.flash(session, "danger", "该预约已撤销或正在撤销处理中，不能进入拍摄。");
            return "redirect:/orders/" + oid;
        }
        if (!support.paid(o, 1)) {
            SessionUtil.flash(session, "danger", "拦截：第一笔款项未到账，不能进入拍摄。");
            return "redirect:/orders/" + oid;
        }
        orderMapper.updateStage(o.getId(), "拍摄中");
        support.log(u, o, "进入拍摄阶段", "");
        return "redirect:/orders/" + oid;
    }

    // ------------------------------------------------------------------ 相册密码

    @PostMapping("/orders/{oid}/album-password")
    @Roles({"admin"})
    public String albumPassword(@PathVariable Integer oid, HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        if (Boolean.TRUE.equals(o.getClosed())) {
            throw new ResponseStatusException(HttpStatus.GONE);
        }
        String code = support.randomAlbumCode();
        orderMapper.updateAlbumPassword(o.getId(), Passwords.hash(code), code, false);
        support.log(u, o, "相册密码重置", "管理员重新生成8位相册密码");
        SessionUtil.flash(session, "success", "已重新生成8位相册密码，请由管理员告知顾客。");
        return "redirect:/orders/" + oid;
    }

    @PostMapping("/orders/{oid}/album-unlock")
    @Roles({"customer"})
    public String albumUnlock(@PathVariable Integer oid,
                             @RequestParam(defaultValue = "") String password,
                             HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        if (o.getAlbumPasswordHash() == null || !Passwords.matches(password, o.getAlbumPasswordHash())) {
            SessionUtil.flash(session, "danger", "相册密码错误。");
        } else {
            SessionUtil.unlockAlbum(session, o.getId());
            orderMapper.updateAlbumUsed(o.getId(), true);
            support.log(u, o, "客户相册验证", "验证成功");
            SessionUtil.flash(session, "success", "相册已解锁，本次登录无需重复输入密码。");
        }
        return "redirect:/orders/" + oid;
    }

    // ------------------------------------------------------------------ 预约

    @PostMapping("/orders/{oid}/appointment/update")
    @Roles({"customer"})
    public String appointmentUpdate(@PathVariable Integer oid,
                                    @RequestParam(defaultValue = "") String appointment_at,
                                    @RequestParam(defaultValue = "") String note,
                                    HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        if (Boolean.TRUE.equals(o.getClosed()) || !"active".equals(o.getAppointmentStatus()) || o.isStageEditable()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (support.paid(o, 1)) {
            // 首款已到账：不再受理客户自助改期，改为线下联系客服处理
            SessionUtil.flash(session, "warning", "首款已到账，预约时间无法再自行修改，请联系客服线下调整。");
            return "redirect:/orders/" + oid;
        }
        LocalDateTime ap;
        try {
            ap = LocalDateTime.parse(appointment_at.trim());
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (ap.isBefore(LocalDateTime.now())) {
            SessionUtil.flash(session, "danger", "预约时间必须晚于当前时间。");
            return "redirect:/orders/" + oid;
        }
        orderMapper.updateAppointment(o.getId(), ap, note.trim(), null);
        support.log(u, o, "客户修改预约时间",
                (o.getAppointmentAt() == null ? "未安排" : o.getAppointmentAt().toString()) + " -> " + ap + "；备注：" + note.trim());
        SessionUtil.flash(session, "success", "预约时间已更新，系统已记录变更。");
        return "redirect:/orders/" + oid;
    }

    @PostMapping("/orders/{oid}/appointment/cancel")
    @Roles({"customer"})
    public String appointmentCancel(@PathVariable Integer oid,
                                    @RequestParam(defaultValue = "") String reason,
                                    HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        if (Boolean.TRUE.equals(o.getClosed()) || !"active".equals(o.getAppointmentStatus()) || o.isStageEditable()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        String r = reason.trim();
        if (r.length() < 2) {
            SessionUtil.flash(session, "warning", "请填写撤销原因。");
            return "redirect:/orders/" + oid;
        }
        if (support.paid(o, 1)) {
            // 首款已到账：不再受理客户自助撤销，改为线下联系客服处理
            SessionUtil.flash(session, "warning", "首款已到账，无法自助撤销预约，请联系客服线下处理。");
            return "redirect:/orders/" + oid;
        }
        orderMapper.updateAppointment(o.getId(), o.getAppointmentAt(), r, "cancelled");
        orderMapper.updateStage(o.getId(), "预约已撤销");
        support.log(u, o, "客户撤销预约", r);
        SessionUtil.flash(session, "success", "预约已撤销。");
        return "redirect:/orders/" + oid;
    }

    @PostMapping("/orders/{oid}/appointment/cancel-confirm")
    @Roles({"admin", "service"})
    public String appointmentCancelConfirm(@PathVariable Integer oid,
                                           @RequestParam(defaultValue = "") String note,
                                           HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        if (!"cancel_requested".equals(o.getAppointmentStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        orderMapper.updateAppointment(o.getId(), o.getAppointmentAt(), o.getAppointmentNote(), "cancelled");
        orderMapper.updateStage(o.getId(), "预约已撤销");
        support.log(u, o, "工作人员确认撤销预约", note);
        SessionUtil.flash(session, "success", "预约撤销已确认。请线下完成退款/结算流程（如适用）。");
        return "redirect:/orders/" + oid;
    }

    // ------------------------------------------------------------------ 归档 / 日志

    @PostMapping("/orders/{oid}/close")
    @Roles({"admin"})
    public String closeOrder(@PathVariable Integer oid, HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        DeliveryBatch latest = deliveryMapper.findLatestConfirmed(o.getId());
        CustomerAcceptance acceptance = reviewMapper.findAcceptance(o.getId());
        int pending = reviewMapper.countRevisionsNotDone(o.getId());

        boolean acceptanceOk = acceptance != null && "accepted".equals(acceptance.getStatus());
        boolean batchAfterAccept = latest != null && acceptanceOk && acceptance.getAcceptedAt() != null
                && latest.getCreatedAt() != null && latest.getCreatedAt().isBefore(acceptance.getAcceptedAt());

        if (!support.paid(o, 3) || latest == null || !acceptanceOk || pending > 0 || batchAfterAccept) {
            SessionUtil.flash(session, "danger",
                    "订单归档需满足：尾款到账、客户验收后已生成最新交付批次、客户明确验收通过且无未完成返修。");
            return "redirect:/orders/" + oid;
        }
        orderMapper.updateClosed(o.getId(), true, "已完结/已归档");
        support.log(u, o, "订单归档", "订单业务流程完结；保留照片文件、交付版本和客户永久下载权限，不删除相册文件");
        SessionUtil.flash(session, "success",
                "订单已归档。客户仍可随时登录下载已确认交付的照片；历史业务记录与照片文件均予以保留。");
        return "redirect:/orders/" + oid;
    }

    @GetMapping("/orders/{oid}/logs")
    @ResponseBody
    public List<Map<String, Object>> orderLogs(@PathVariable Integer oid, HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        List<ActivityLog> rows = logMapper.listByOrder(o.getId());
        List<Map<String, Object>> out = new ArrayList<>();
        for (ActivityLog r : rows) {
            if ("customer".equals(u.getRole()) && !(List.of("样片发布", "照片批注", "批注处理状态",
                    "提交返修申请", "更新返修申请状态", "最终交付批次确认").contains(r.getAction()))) {
                continue;
            }
            User actor = userMapper.findById(r.getActorId());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("time", r.getCreatedAt() == null ? "" : r.getCreatedAt().toString());
            m.put("actor", actor == null ? r.getActorUsername() : actor.getDisplayName());
            m.put("action", r.getAction());
            m.put("detail", r.getDetail());
            out.add(m);
        }
        return out;
    }

    // ------------------------------------------------------------------ 套餐

    @PostMapping("/packages/create")
    @Roles({"admin"})
    public String packageCreate(@RequestParam String name,
                                @RequestParam(defaultValue = "") String description,
                                @RequestParam Integer price,
                                @RequestParam Integer quota,
                                HttpSession session) {
        User u = support.me(session);
        if (price < 0 || quota < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        Package p = new Package();
        p.setStoreId(u.getStoreId());
        p.setName(name.trim());
        p.setPrice(price);
        p.setRetouchQuota(quota);
        p.setRawIncluded(true);
        p.setDescription(description.trim());
        p.setActive(true);
        packageMapper.insert(p);
        support.log(u, null, "套餐新增", p.getName() + " / " + p.getPrice() + " / " + p.getRetouchQuota());
        SessionUtil.flash(session, "success", "套餐已新增");
        return "redirect:/";
    }

    @PostMapping("/packages/{pid}/toggle")
    @Roles({"admin"})
    public String packageToggle(@PathVariable Integer pid, HttpSession session) {
        User u = support.me(session);
        Package p = packageMapper.findInStore(pid, u.getStoreId());
        if (p == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        boolean next = !Boolean.TRUE.equals(p.getActive());
        packageMapper.updateActive(p.getId(), next);
        support.log(u, null, "套餐上下架", p.getName() + ": " + next);
        return "redirect:/";
    }
}
