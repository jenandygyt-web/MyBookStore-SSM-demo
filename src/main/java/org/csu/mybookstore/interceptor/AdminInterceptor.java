package org.csu.mybookstore.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.csu.mybookstore.dto.SessionUser;
import org.csu.mybookstore.entity.User;
import org.csu.mybookstore.service.AuthService;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 后台管理拦截器：/admin 与 /admin/** 的角色守卫。
 * 未登录 → 跳登录页；已登录但非管理员 → 403（不是 500，也不跳登录页，避免让人误以为密码错了）。
 * <p>
 * 为什么不信任 Session 里的 admin 快照：LoginInterceptor 只在 /cart /checkout /orders
 * 等前台受保护路径上做「回查数据库 + 刷新 admin 标记」，/admin/** 不在其中。
 * 若本拦截器只看 Session，管理员身份被取消后旧会话仍能继续访问后台。
 * 因此这里必须自己做一次同样的回查，D5「取消管理员后对方刷新即 403」才能成立。
 */
@Component
public class AdminInterceptor implements HandlerInterceptor {

    /** 403 提示页路由：非管理员被 forward 到这里渲染 admin/403.html。 */
    private static final String FORBIDDEN_PATH = "/admin/forbidden";

    private final AuthService authService;

    public AdminInterceptor(AuthService authService) {
        this.authService = authService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        // 403 提示页自身必须放行：forward 会再次经过本拦截器，不放行会无限递归
        if (FORBIDDEN_PATH.equals(request.getRequestURI())) {
            return true;
        }
        HttpSession session = request.getSession(false);
        SessionUser sessionUser = session == null
                ? null : (SessionUser) session.getAttribute(SessionUser.SESSION_KEY);
        if (sessionUser == null) {
            LoginInterceptor.redirectToLogin(request, response);
            return false;
        }
        // 与 LoginInterceptor 相同的回查口径：账号存在且启用，admin 标记变化时同步刷新 Session
        User user = authService.findById(sessionUser.id()).orElse(null);
        if (user == null || !Integer.valueOf(1).equals(user.getStatus())) {
            session.invalidate();
            LoginInterceptor.redirectToLogin(request, response);
            return false;
        }
        boolean admin = Integer.valueOf(1).equals(user.getIsAdmin());
        if (sessionUser.admin() != admin) {
            session.setAttribute(SessionUser.SESSION_KEY, new SessionUser(
                    user.getId(), user.getUsername(), user.getDisplayName(), admin));
        }
        if (!admin) {
            // 用 setStatus(403) + forward 而不是 sendError：sendError 会走 error.html（只有 status 与 error，
            // 没有友好文案）；forward 到 /admin/forbidden 由 AdminDashboardController 渲染专用 403 页
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            request.getRequestDispatcher(FORBIDDEN_PATH).forward(request, response);
            return false;
        }
        return true;
    }
}
