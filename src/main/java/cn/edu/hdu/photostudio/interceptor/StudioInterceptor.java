package cn.edu.hdu.photostudio.interceptor;

import cn.edu.hdu.photostudio.mapper.LogMapper;
import cn.edu.hdu.photostudio.mapper.UserMapper;
import cn.edu.hdu.photostudio.pojo.ActivityLog;
import cn.edu.hdu.photostudio.pojo.User;
import cn.edu.hdu.photostudio.util.Roles;
import cn.edu.hdu.photostudio.util.SessionUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 一次拦截器完成原 Flask 中的三件事：
 * 1) me()：把当前登录用户放进 request，供所有页面使用；
 * 2) login_required / roles：未登录跳登录页，角色不符返回 403；
 * 3) after_app_request 的审计日志：登录用户的写操作统一记一条 activity_log。
 */
@Component
public class StudioInterceptor implements HandlerInterceptor {

    private final UserMapper userMapper;
    private final LogMapper logMapper;

    public StudioInterceptor(UserMapper userMapper, LogMapper logMapper) {
        this.userMapper = userMapper;
        this.logMapper = logMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        HttpSession session = request.getSession(true);

        // CSRF 令牌：模板里的隐藏域沿用原来的 csrf_token 输入，不改变页面结构
        if (session.getAttribute(SessionUtil.CSRF) == null) {
            session.setAttribute(SessionUtil.CSRF, UUID.randomUUID().toString().replace("-", ""));
        }
        request.setAttribute("csrfToken", session.getAttribute(SessionUtil.CSRF));

        Integer uid = SessionUtil.currentUid(session);
        if (uid != null) {
            User u = userMapper.findById(uid);
            if (u != null && Boolean.TRUE.equals(u.getActive())) {
                request.setAttribute("currentUser", u);
            } else {
                session.removeAttribute(SessionUtil.UID);
            }
        }

        String path = request.getRequestURI();
        boolean publicPath = path.equals("/login") || path.equals("/favicon.ico");
        User user = SessionUtil.currentUser(request);

        if (user == null && !publicPath) {
            response.sendRedirect("/login");
            return false;
        }

        if (handler instanceof HandlerMethod) {
            Roles roles = ((HandlerMethod) handler).getMethodAnnotation(Roles.class);
            if (roles != null) {
                if (user == null) {
                    response.sendRedirect("/login");
                    return false;
                }
                List<String> allowed = Arrays.asList(roles.value());
                if (!allowed.contains(user.getRole())) {
                    response.sendError(HttpServletResponse.SC_FORBIDDEN);
                    return false;
                }
            }
        }
        return true;
    }

    @Override
    public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler,
                           org.springframework.web.servlet.ModelAndView modelAndView) {
        // 把 session 里的 flash 提示搬到本次渲染的模型里，渲染后即清空
        HttpSession session = request.getSession(false);
        if (session == null) {
            return;
        }
        // 重定向响应不消费 flash，留给下一次真正渲染页面的请求
        if (modelAndView == null || modelAndView.getViewName() == null
                || modelAndView.getViewName().startsWith("redirect:")) {
            return;
        }
        Object flashes = session.getAttribute(SessionUtil.FLASHES);
        session.removeAttribute(SessionUtil.FLASHES);
        modelAndView.addObject("flashes", flashes == null ? List.of() : flashes);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        try {
            User user = SessionUtil.currentUser(request);
            if (user == null) {
                return;
            }
            String method = request.getMethod();
            if (!(method.equals("POST") || method.equals("PUT") || method.equals("PATCH") || method.equals("DELETE"))) {
                return;
            }
            ActivityLog log = new ActivityLog();
            log.setActorId(user.getId());
            log.setActorRole(user.getRole());
            log.setActorUsername(user.getUsername());
            log.setAction("HTTP操作：" + request.getRequestURI());
            log.setTarget(request.getRequestURI());
            log.setDetail(method + " " + request.getRequestURI());
            log.setResult(response.getStatus() < 400 ? "success" : "blocked_or_failed");
            log.setHttpStatus(response.getStatus());
            log.setIpAddress(clientIp(request));
            log.setCreatedAt(LocalDateTime.now());
            logMapper.insert(log);
        } catch (Exception ignored) {
            // 审计日志失败不影响主流程，等价于 Flask 里的 try/except + rollback
        }
    }

    private String clientIp(HttpServletRequest request) {
        String fwd = request.getHeader("X-Forwarded-For");
        return fwd != null ? fwd : request.getRemoteAddr();
    }
}
