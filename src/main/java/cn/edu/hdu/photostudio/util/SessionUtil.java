package cn.edu.hdu.photostudio.util;

import cn.edu.hdu.photostudio.pojo.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 会话工具：对应原 Flask 的 session / flash / me() / login_required
 */
public final class SessionUtil {

    public static final String UID = "uid";
    public static final String FLASHES = "flashes";
    public static final String CSRF = "csrf_token";
    public static final String ALBUM_PREFIX = "album:";

    private SessionUtil() {
    }

    /** 当前登录用户（拦截器已放入 request 属性） */
    public static User currentUser(HttpServletRequest request) {
        Object u = request.getAttribute("currentUser");
        return u instanceof User ? (User) u : null;
    }

    /** 当前登录用户（从 session 里的 uid 取，控制器内部使用） */
    public static Integer currentUid(HttpSession session) {
        Object v = session == null ? null : session.getAttribute(UID);
        return v instanceof Integer ? (Integer) v : null;
    }

    /** 写入一条 flash 提示，对应 Flask 的 flash(message, category) */
    @SuppressWarnings("unchecked")
    public static void flash(HttpSession session, String category, String message) {
        if (session == null) {
            return;
        }
        List<Map<String, String>> list = (List<Map<String, String>>) session.getAttribute(FLASHES);
        if (list == null) {
            list = new ArrayList<>();
        }
        Map<String, String> m = new LinkedHashMap<>();
        m.put("category", category);
        m.put("message", message);
        list.add(m);
        session.setAttribute(FLASHES, list);
    }

    /** 相册是否已在本会话解锁：对应原 Flask 的 session['album:<id>'] */
    public static boolean albumUnlocked(HttpSession session, Integer orderId) {
        return session != null && Boolean.TRUE.equals(session.getAttribute(ALBUM_PREFIX + orderId));
    }

    public static void unlockAlbum(HttpSession session, Integer orderId) {
        session.setAttribute(ALBUM_PREFIX + orderId, Boolean.TRUE);
    }
}
