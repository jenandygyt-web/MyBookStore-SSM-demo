package org.csu.mybookstore.controller.admin;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.servlet.http.HttpSession;
import org.csu.mybookstore.dto.SessionUser;
import org.csu.mybookstore.entity.User;
import org.csu.mybookstore.service.UserService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * 后台用户管理：列表、禁用/启用、调整管理员角色。
 * 三条守卫（不能禁自己 / 不能取消自己管理员 / 至少保留一名可用管理员）在 UserService 校验，
 * 本类只做 try-catch → flash 回跳：error.html 只渲染 ${status}/${error} 不渲染 ${message}，
 * 直接抛异常用户看不到友好文案。
 * 全部写操作 PRG：POST 无论成败一律 redirect，刷新不会重复提交；行内操作 redirect 保留筛选条件。
 */
@Controller
@RequestMapping("/admin/users")
public class AdminUserController {

    private final UserService userService;

    public AdminUserController(UserService userService) {
        this.userService = userService;
    }

    /** 用户列表：keyword 筛选 + 分页；currentAdminId 供模板标记「当前账号」并禁用对自己的操作按钮。 */
    @GetMapping
    public String list(@RequestParam(value = "keyword", required = false) String keyword,
                       @RequestParam(value = "page", defaultValue = "1") int page,
                       HttpSession session, Model model) {
        Page<User> result = userService.adminPage(keyword, page);
        model.addAttribute("page", result);
        model.addAttribute("keyword", keyword == null ? "" : keyword);
        model.addAttribute("currentAdminId", currentAdminId(session));
        return "admin/user-list";
    }

    /** 禁用/启用：enabled 由行内表单隐藏字段回传目标值；成功回列表并保留筛选，失败 flash 原因。 */
    @PostMapping("/{id}/status")
    public String updateStatus(@PathVariable("id") Long id,
                               @RequestParam(value = "enabled", defaultValue = "1") int enabled,
                               @RequestParam(value = "keyword", required = false) String keyword,
                               @RequestParam(value = "page", defaultValue = "1") int page,
                               HttpSession session, RedirectAttributes ra) {
        try {
            userService.adminUpdateStatus(currentAdminId(session), id, enabled == 1);
            ra.addFlashAttribute("msg", enabled == 1 ? "账号已启用" : "账号已禁用");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/users" + listQuery(keyword, page);
    }

    /** 调整管理员角色：admin 由行内表单隐藏字段回传目标值；成功回列表并保留筛选，失败 flash 原因。 */
    @PostMapping("/{id}/role")
    public String updateRole(@PathVariable("id") Long id,
                             @RequestParam(value = "admin", defaultValue = "1") int admin,
                             @RequestParam(value = "keyword", required = false) String keyword,
                             @RequestParam(value = "page", defaultValue = "1") int page,
                             HttpSession session, RedirectAttributes ra) {
        try {
            userService.adminUpdateRole(currentAdminId(session), id, admin == 1);
            ra.addFlashAttribute("msg", admin == 1 ? "已设为管理员" : "已取消管理员");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/users" + listQuery(keyword, page);
    }

    /** 当前登录管理员 id：AdminInterceptor 已保证 /admin/** 下 session 存在且是管理员。 */
    private static Long currentAdminId(HttpSession session) {
        SessionUser user = (SessionUser) session.getAttribute(SessionUser.SESSION_KEY);
        return user == null ? null : user.id();
    }

    /** 列表 redirect 的查询串：按当前筛选条件回跳，keyword 为空不输出。 */
    private static String listQuery(String keyword, int page) {
        StringBuilder query = new StringBuilder("?page=").append(Math.max(1, page));
        if (keyword != null && !keyword.isBlank()) {
            query.append("&keyword=").append(URLEncoder.encode(keyword.trim(), StandardCharsets.UTF_8));
        }
        return query.toString();
    }
}
