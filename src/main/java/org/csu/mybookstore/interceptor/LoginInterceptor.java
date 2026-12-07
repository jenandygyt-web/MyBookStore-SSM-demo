package org.csu.mybookstore.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.csu.mybookstore.dto.SessionUser;
import org.csu.mybookstore.entity.User;
import org.csu.mybookstore.service.AuthService;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * 登录拦截器：未登录访问受保护页面时跳转登录页，并带上回跳地址。
 * 每次放行前回查数据库：账号被删除或被禁用时立即让会话失效，
 * 管理员角色被调整时同步刷新 Session 中的权限标记，避免旧会话继续沿用过期状态。
 */
@Component
public class LoginInterceptor implements HandlerInterceptor {

    private final AuthService authService;

    public LoginInterceptor(AuthService authService) {
        this.authService = authService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        HttpSession session = request.getSession(false);
        SessionUser sessionUser = session == null
                ? null : (SessionUser) session.getAttribute(SessionUser.SESSION_KEY);
        if (sessionUser == null) {
            redirectToLogin(request, response);
            return false;
        }
        User user = authService.findById(sessionUser.id()).orElse(null);
        if (user == null || !Integer.valueOf(1).equals(user.getStatus())) {
            session.invalidate();
            redirectToLogin(request, response);
            return false;
        }
        boolean admin = Integer.valueOf(1).equals(user.getIsAdmin());
        if (sessionUser.admin() != admin) {
            session.setAttribute(SessionUser.SESSION_KEY, new SessionUser(
                    user.getId(), user.getUsername(), user.getDisplayName(), admin));
        }
        return true;
    }

    /** 包级可见：AdminInterceptor 复用同一套「未登录 → 登录页 + 回跳地址」逻辑，避免复制粘贴两份。 */
    static void redirectToLogin(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String target = request.getRequestURI();
        if (request.getQueryString() != null && !request.getQueryString().isBlank()) {
            target = target + "?" + request.getQueryString();
        }
        response.sendRedirect(request.getContextPath() + "/login?redirect="
                + URLEncoder.encode(target, StandardCharsets.UTF_8));
    }
}