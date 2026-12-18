package cn.edu.hdu.photostudio.controller;

import cn.edu.hdu.photostudio.mapper.LogMapper;
import cn.edu.hdu.photostudio.mapper.PackageMapper;
import cn.edu.hdu.photostudio.mapper.StoreMapper;
import cn.edu.hdu.photostudio.mapper.UserMapper;
import cn.edu.hdu.photostudio.mapper.OrderMapper;
import cn.edu.hdu.photostudio.pojo.Order;
import cn.edu.hdu.photostudio.pojo.User;
import cn.edu.hdu.photostudio.service.Support;
import cn.edu.hdu.photostudio.util.Passwords;
import cn.edu.hdu.photostudio.util.Roles;
import cn.edu.hdu.photostudio.util.SessionUtil;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 登录 / 退出 / 首页工作台 / 新手引导
 * 对应原 Flask 路由：/login、/logout、/、/guide/done、/guide/reopen
 */
@Controller
public class AuthController {

    private final UserMapper userMapper;
    private final OrderMapper orderMapper;
    private final PackageMapper packageMapper;
    private final LogMapper logMapper;
    private final StoreMapper storeMapper;
    private final Support support;

    public AuthController(UserMapper userMapper, OrderMapper orderMapper, PackageMapper packageMapper,
                          LogMapper logMapper, StoreMapper storeMapper, Support support) {
        this.userMapper = userMapper;
        this.orderMapper = orderMapper;
        this.packageMapper = packageMapper;
        this.logMapper = logMapper;
        this.storeMapper = storeMapper;
        this.support = support;
    }

    @GetMapping("/login")
    public String loginPage(HttpSession session) {
        if (SessionUtil.currentUid(session) != null) {
            return "redirect:/";
        }
        return "login";
    }

    @PostMapping("/login")
    public String login(@RequestParam(defaultValue = "") String username,
                        @RequestParam(defaultValue = "") String password,
                        HttpSession session,
                        jakarta.servlet.http.HttpServletRequest request) {
        User u = userMapper.findByUsername(username);
        if (u != null && Boolean.TRUE.equals(u.getActive()) && Passwords.matches(password, u.getPasswordHash())) {
            session.invalidate();                       // 等价于 Flask 的 session.clear()
            HttpSession fresh = request.getSession(true);
            fresh.setAttribute(SessionUtil.UID, u.getId());
            SessionUtil.flash(fresh, "success", "登录成功。");
            return "redirect:/";
        }
        SessionUtil.flash(session, "danger", "账号或密码错误。");
        return "redirect:/login";
    }

    @PostMapping("/logout")
    public String logout(HttpSession session) {
        User u = support.me(session);
        support.log(u, null, "退出登录", "");
        session.invalidate();
        return "redirect:/login";
    }

    /** 工作台，对应原 Flask 的 home() */
    @GetMapping("/")
    public String home(HttpSession session, Model model) {
        User u = support.me(session);
        List<Order> orders = support.visibleOrders(u);

        List<Order> appointments = new java.util.ArrayList<>();
        for (Order o : orders) {
            if (o.getAppointmentAt() != null && !Boolean.TRUE.equals(o.getClosed())
                    && !"cancelled".equals(o.getAppointmentStatus())) {
                appointments.add(o);
            }
        }
        appointments.sort(java.util.Comparator.comparing(Order::getAppointmentAt));

        List<User> users = userMapper.listByStore(u.getStoreId());
        java.util.Map<Integer, String> userNames = new java.util.HashMap<>();
        for (User x : users) {
            userNames.put(x.getId(), x.getDisplayName());
        }

        java.util.LinkedHashSet<String> stages = new java.util.LinkedHashSet<>();
        int openCount = 0;
        int closedCount = 0;
        for (Order o : orders) {
            stages.add(o.getStage());
            if (Boolean.TRUE.equals(o.getClosed())) {
                closedCount++;
            } else {
                openCount++;
            }
        }

        model.addAttribute("currentUser", u);
        model.addAttribute("roleNames", Support.ROLE_NAMES);
        model.addAttribute("orders", orders);
        model.addAttribute("openCount", openCount);
        model.addAttribute("closedCount", closedCount);
        model.addAttribute("stageOptions", stages);
        model.addAttribute("userNames", userNames);
        model.addAttribute("packages", packageMapper.listByStore(u.getStoreId()));
        model.addAttribute("users", users);
        model.addAttribute("tasks", logMapper.listTasksByAssignee(u.getId()));
        model.addAttribute("appointments", appointments);
        model.addAttribute("staffRolePairs", Support.STAFF_ROLE_PAIRS);
        model.addAttribute("nowYear", LocalDateTime.now().getYear());
        return "dashboard";
    }

    @PostMapping("/guide/done")
    @Roles({"customer"})
    public String guideDone(HttpSession session) {
        User u = support.me(session);
        userMapper.updateGuideCompleted(u.getId(), true);
        support.log(u, null, "客户首次使用引导完成", "");
        return "redirect:/";
    }

    @PostMapping("/guide/reopen")
    @Roles({"customer"})
    public String guideReopen(HttpSession session) {
        User u = support.me(session);
        userMapper.updateGuideCompleted(u.getId(), false);
        support.log(u, null, "客户重新打开使用引导", "");
        return "redirect:/";
    }
}
