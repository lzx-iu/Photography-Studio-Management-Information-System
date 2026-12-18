package cn.edu.hdu.photostudio.controller;

import cn.edu.hdu.photostudio.mapper.LogMapper;
import cn.edu.hdu.photostudio.mapper.OrderMapper;
import cn.edu.hdu.photostudio.mapper.UserMapper;
import cn.edu.hdu.photostudio.pojo.ActivityLog;
import cn.edu.hdu.photostudio.pojo.Message;
import cn.edu.hdu.photostudio.pojo.Order;
import cn.edu.hdu.photostudio.pojo.User;
import cn.edu.hdu.photostudio.pojo.WorkTask;
import cn.edu.hdu.photostudio.service.Support;
import cn.edu.hdu.photostudio.util.Roles;
import cn.edu.hdu.photostudio.util.SessionUtil;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 审计日志查询、工作任务、站内客户沟通
 * 对应原 Flask 的 admin_logs / task_create / task_status / send_message
 */
@Controller
public class AdminController {

    private final Support support;
    private final LogMapper logMapper;
    private final UserMapper userMapper;
    private final OrderMapper orderMapper;

    public AdminController(Support support, LogMapper logMapper, UserMapper userMapper, OrderMapper orderMapper) {
        this.support = support;
        this.logMapper = logMapper;
        this.userMapper = userMapper;
        this.orderMapper = orderMapper;
    }

    @GetMapping("/admin/logs")
    @Roles({"admin"})
    public String adminLogs(@RequestParam(defaultValue = "") String role,
                            @RequestParam(defaultValue = "") String username,
                            @RequestParam(defaultValue = "") String action,
                            @RequestParam(defaultValue = "") String start,
                            @RequestParam(defaultValue = "") String end,
                            HttpSession session, Model model) {
        User u = support.me(session);
        LocalDateTime startAt = parseDate(start, false);
        LocalDateTime endAt = parseDate(end, true);
        List<ActivityLog> rows = logMapper.search(u.getStoreId(), role.trim(), username.trim(), action.trim(),
                startAt, endAt, 500);

        model.addAttribute("currentUser", u);
        model.addAttribute("roleNames", Support.ROLE_NAMES);
        model.addAttribute("rows", rows);
        model.addAttribute("filters", java.util.Map.of("role", role.trim(), "username", username.trim(),
                "action", action.trim(), "start", start.trim(), "end", end.trim()));
        model.addAttribute("nowYear", LocalDateTime.now().getYear());
        return "admin_logs";
    }

    private LocalDateTime parseDate(String raw, boolean endOfRange) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            LocalDate d = LocalDate.parse(raw.trim());
            return endOfRange ? d.plusDays(1).atStartOfDay() : d.atStartOfDay();
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    @PostMapping("/tasks/create")
    @Roles({"admin"})
    public String taskCreate(@RequestParam Integer assigned_to,
                             @RequestParam(defaultValue = "") String title,
                             @RequestParam(defaultValue = "") String description,
                             @RequestParam(required = false) String due_at,
                             @RequestParam(required = false) String order_id,
                             HttpSession session) {
        User u = support.me(session);
        User assignee = userMapper.findById(assigned_to);
        if (assignee == null || !assignee.getStoreId().equals(u.getStoreId())
                || !Boolean.TRUE.equals(assignee.getActive())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        LocalDateTime due = null;
        if (due_at != null && !due_at.isBlank()) {
            due = LocalDateTime.parse(due_at.trim());
        }
        Order order = null;
        if (order_id != null && !order_id.isBlank()) {
            order = support.requireOrder(Integer.valueOf(order_id.trim()), u);
        }
        if (title.trim().isEmpty() || !List.of("service", "photographer", "retoucher").contains(assignee.getRole())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        WorkTask t = new WorkTask();
        t.setStoreId(u.getStoreId());
        t.setOrderId(order == null ? null : order.getId());
        t.setAssignedTo(assignee.getId());
        t.setCreatedBy(u.getId());
        t.setTitle(title.trim());
        t.setDescription(description.trim());
        t.setDueAt(due);
        t.setStatus("todo");
        t.setCreatedAt(LocalDateTime.now());
        logMapper.insertTask(t);
        support.log(u, order, "创建工作任务", "任务#" + t.getId() + " 分配给" + assignee.getUsername() + "：" + t.getTitle());
        SessionUtil.flash(session, "success", "任务已分配。");
        return "redirect:/";
    }

    @PostMapping("/tasks/{tid}/status")
    public String taskStatus(@PathVariable Integer tid,
                             @RequestParam String status,
                             HttpSession session) {
        User u = support.me(session);
        WorkTask t = logMapper.findTask(tid);
        if (t == null || !t.getStoreId().equals(u.getStoreId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        if (!List.of("admin", "service", "photographer", "retoucher").contains(u.getRole())
                || (!"admin".equals(u.getRole()) && !u.getId().equals(t.getAssignedTo()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (!List.of("todo", "doing", "done").contains(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        logMapper.updateTaskStatus(t.getId(), status);
        Order o = t.getOrderId() == null ? null : orderMapper.findById(t.getOrderId());
        support.log(u, o, "更新任务状态", "任务#" + t.getId() + " -> " + status);
        return "redirect:/";
    }

    @PostMapping("/orders/{oid}/messages")
    @Roles({"customer", "service"})
    public String sendMessage(@PathVariable Integer oid,
                              @RequestParam(defaultValue = "") String body,
                              HttpSession session) {
        User u = support.me(session);
        Order o = support.requireOrder(oid, u);
        if (Boolean.TRUE.equals(o.getClosed())) {
            throw new ResponseStatusException(HttpStatus.GONE);
        }

        User recipient;
        if ("service".equals(u.getRole())) {
            recipient = userMapper.findActiveByRole(o.getStoreId(), "customer", o.getCustomerId());
            if (recipient == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
        } else {
            if (!u.getId().equals(o.getCustomerId()) || o.getCustomerServiceId() == null) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            }
            recipient = userMapper.findActiveByRole(o.getStoreId(), "service", o.getCustomerServiceId());
            if (recipient == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
        }

        String text = body.trim();
        if (text.isEmpty() || text.length() > 2000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        Message m = new Message();
        m.setOrderId(o.getId());
        m.setSenderId(u.getId());
        m.setRecipientId(recipient.getId());
        m.setBody(text);
        m.setCreatedAt(LocalDateTime.now());
        logMapper.insertMessage(m);
        support.log(u, o, "客户沟通消息", "发送给" + recipient.getDisplayName() + "，内容长度" + text.length());
        SessionUtil.flash(session, "success", "消息已发送。");
        return "redirect:/orders/" + oid;
    }
}
