package cn.edu.hdu.photostudio.service;

import cn.edu.hdu.photostudio.mapper.DeliveryMapper;
import cn.edu.hdu.photostudio.mapper.LogMapper;
import cn.edu.hdu.photostudio.mapper.OrderMapper;
import cn.edu.hdu.photostudio.mapper.PaymentMapper;
import cn.edu.hdu.photostudio.mapper.PhotoMapper;
import cn.edu.hdu.photostudio.mapper.UserMapper;
import cn.edu.hdu.photostudio.pojo.ActivityLog;
import cn.edu.hdu.photostudio.pojo.Order;
import cn.edu.hdu.photostudio.pojo.Payment;
import cn.edu.hdu.photostudio.pojo.Photo;
import cn.edu.hdu.photostudio.pojo.User;
import cn.edu.hdu.photostudio.util.SessionUtil;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 公共业务帮助方法，对应原 Flask routes.py 顶部的 me() / get_order() / paid() / quota() / log() 等函数
 */
@Component
public class Support {

    public static final Map<String, String> ROLE_NAMES = new LinkedHashMap<>();

    static {
        ROLE_NAMES.put("customer", "客户");
        ROLE_NAMES.put("service", "客服");
        ROLE_NAMES.put("admin", "管理员");
        ROLE_NAMES.put("retoucher", "修图师");
        ROLE_NAMES.put("photographer", "摄影师");
    }

    private static final String CODE_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    /** 模板里用于渲染「分配客服/摄影师/修图师」三个下拉的字段-角色对 */
    public static final List<Map<String, String>> STAFF_ROLE_PAIRS = List.of(
            Map.of("key", "service_id", "value", "service"),
            Map.of("key", "photographer_id", "value", "photographer"),
            Map.of("key", "retoucher_id", "value", "retoucher"));

    private final SecureRandom random = new SecureRandom();

    private final UserMapper userMapper;
    private final OrderMapper orderMapper;
    private final PaymentMapper paymentMapper;
    private final PhotoMapper photoMapper;
    private final DeliveryMapper deliveryMapper;
    private final LogMapper logMapper;

    public Support(UserMapper userMapper, OrderMapper orderMapper, PaymentMapper paymentMapper,
                   PhotoMapper photoMapper, DeliveryMapper deliveryMapper, LogMapper logMapper) {
        this.userMapper = userMapper;
        this.orderMapper = orderMapper;
        this.paymentMapper = paymentMapper;
        this.photoMapper = photoMapper;
        this.deliveryMapper = deliveryMapper;
        this.logMapper = logMapper;
    }

    /** 当前登录用户；用户被停用则视为未登录 */
    public User me(HttpSession session) {
        Integer uid = SessionUtil.currentUid(session);
        if (uid == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        User u = userMapper.findById(uid);
        if (u == null || !Boolean.TRUE.equals(u.getActive())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return u;
    }

    /** 取订单并做门店与角色可见性校验，对应原 get_order() */
    public Order requireOrder(Integer oid, User u) {
        Order o = orderMapper.findById(oid);
        if (o == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        if (!o.getStoreId().equals(u.getStoreId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        switch (u.getRole()) {
            case "customer":
                if (!u.getId().equals(o.getCustomerId())) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                }
                break;
            case "service":
                if (!u.getId().equals(o.getCustomerServiceId())) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                }
                break;
            case "photographer":
                if (!u.getId().equals(o.getPhotographerId())) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                }
                break;
            case "retoucher":
                if (!u.getId().equals(o.getRetoucherId())) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                }
                break;
            default:
                break;
        }
        return o;
    }

    public List<Order> visibleOrders(User u) {
        return orderMapper.listVisible(u.getStoreId(), u.getRole(), u.getId());
    }

    public boolean paid(Order o, int sequence) {
        Payment p = paymentMapper.findByOrderAndSequence(o.getId(), sequence);
        return p != null && "paid".equals(p.getStatus());
    }

    /** 精修额度 = 套餐额度 + 已确认加购张数 */
    public int quota(Order o) {
        int base = o.getRetouchQuota() == null ? 0 : o.getRetouchQuota();
        return base + deliveryMapper.sumConfirmedAddons(o.getId());
    }

    public List<Photo> livePhotos(Order o) {
        return photoMapper.listLiveByOrder(o.getId());
    }

    /** 8 位相册密码 */
    public String randomAlbumCode() {
        StringBuilder sb = new StringBuilder(8);
        for (int i = 0; i < 8; i++) {
            sb.append(CODE_CHARS.charAt(random.nextInt(CODE_CHARS.length())));
        }
        return sb.toString();
    }

    /** 统一审计日志写入，对应原 Flask 的 log(action, order, detail) */
    public void log(User u, Order o, String action, String detail) {
        ActivityLog log = new ActivityLog();
        log.setOrderId(o == null ? null : o.getId());
        log.setActorId(u.getId());
        log.setActorRole(u.getRole());
        log.setActorUsername(u.getUsername());
        log.setAction(action);
        log.setTarget(o == null ? null : o.getCode());
        log.setDetail(detail);
        log.setResult("success");
        log.setCreatedAt(LocalDateTime.now());
        logMapper.insert(log);
    }
}
