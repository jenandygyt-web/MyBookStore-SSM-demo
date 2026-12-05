package org.csu.mybookstore.controller;

import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.csu.mybookstore.dto.LoginForm;
import org.csu.mybookstore.dto.PasswordForm;
import org.csu.mybookstore.dto.ProfileForm;
import org.csu.mybookstore.dto.RegisterForm;
import org.csu.mybookstore.dto.SessionUser;
import org.csu.mybookstore.dto.UserProfileView;
import org.csu.mybookstore.entity.User;
import org.csu.mybookstore.service.AuthService;
import org.csu.mybookstore.service.CartService;
import org.csu.mybookstore.service.CategoryService;
import org.csu.mybookstore.service.ProductService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/**
 * 账号相关页面：登录、注册、登出、个人资料、修改密码。
 * 业务规则在 AuthService，本类只做表单绑定、Session 与视图跳转。
 */
@Controller
public class AccountController {

    /** 登录页右侧书封堆叠取推荐位条数 */
    private static final int LOGIN_PICK_LIMIT = 3;

    private final AuthService authService;

    private final ProductService productService;

    private final CategoryService categoryService;

    private final CartService cartService;

    public AccountController(AuthService authService, ProductService productService,
                             CategoryService categoryService, CartService cartService) {
        this.authService = authService;
        this.productService = productService;
        this.categoryService = categoryService;
        this.cartService = cartService;
    }

    @ModelAttribute("year")
    public int year() {
        return java.time.Year.now().getValue();
    }

    /** 顶部角标：与 PageController 同一口径，未登录为 0 */
    @ModelAttribute("cartCount")
    public int cartCount(HttpSession session) {
        SessionUser su = (SessionUser) session.getAttribute(SessionUser.SESSION_KEY);
        return cartService.count(su == null ? null : su.id());
    }

    @GetMapping({"/login", "/SignonForm.html"})
    public String loginPage(@RequestParam(value = "redirect", required = false) String redirect, Model model) {
        model.addAttribute("picks", productService.listBySortOrder(LOGIN_PICK_LIMIT));
        model.addAttribute("redirect", redirect == null ? "" : redirect);
        return "login";
    }

    @PostMapping("/login")
    public String doLogin(@Valid @ModelAttribute LoginForm form, BindingResult binding,
                          @RequestParam(value = "redirect", required = false) String redirect,
                          HttpSession session, Model model) {
        if (binding.hasErrors()) {
            return loginError(model, binding.getAllErrors().get(0).getDefaultMessage(), redirect, false);
        }
        try {
            User user = authService.authenticate(form.getUsername(), form.getPassword());
            session.setAttribute(SessionUser.SESSION_KEY, toSessionUser(user));
            return "redirect:" + safeRedirect(redirect);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return loginError(model, e.getMessage(), redirect, false);
        }
    }

    @PostMapping("/register")
    public String doRegister(@Valid @ModelAttribute RegisterForm form, BindingResult binding,
                             HttpSession session, Model model) {
        if (binding.hasErrors()) {
            return loginError(model, binding.getAllErrors().get(0).getDefaultMessage(), null, true);
        }
        try {
            User user = authService.register(form);
            session.setAttribute(SessionUser.SESSION_KEY, toSessionUser(user));
            return "redirect:/home";
        } catch (IllegalArgumentException e) {
            return loginError(model, e.getMessage(), null, true);
        }
    }

    @GetMapping("/logout")
    public String logout(HttpSession session) {
        session.invalidate();
        return "redirect:/login";
    }

    @GetMapping({"/profile", "/EditProfile.html"})
    public String profile(HttpSession session, Model model) {
        model.addAttribute("profile", toProfileView(currentUser(session)));
        return "profile";
    }

    @PostMapping("/profile")
    public String saveProfile(@Valid @ModelAttribute ProfileForm form, BindingResult binding,
                              HttpSession session, RedirectAttributes ra) {
        if (binding.hasErrors()) {
            ra.addFlashAttribute("error", binding.getAllErrors().get(0).getDefaultMessage());
            return "redirect:/profile";
        }
        User user = currentUser(session);
        authService.updateProfile(user.getId(), form);
        session.setAttribute(SessionUser.SESSION_KEY, new SessionUser(
                user.getId(), user.getUsername(),
                hasText(form.getDisplayName()) ? form.getDisplayName().trim() : user.getUsername(),
                Integer.valueOf(1).equals(user.getIsAdmin())));
        ra.addFlashAttribute("msg", "资料已保存");
        return "redirect:/profile";
    }

    @GetMapping({"/password", "/ChangePassword.html"})
    public String passwordPage() {
        return "password";
    }

    @PostMapping("/password")
    public String savePassword(@Valid @ModelAttribute PasswordForm form, BindingResult binding,
                               HttpSession session, RedirectAttributes ra) {
        if (binding.hasErrors()) {
            ra.addFlashAttribute("error", binding.getAllErrors().get(0).getDefaultMessage());
            return "redirect:/password";
        }
        if (!form.getNewPassword().equals(form.getConfirmPassword())) {
            ra.addFlashAttribute("error", "两次输入的新密码不一致");
            return "redirect:/password";
        }
        User user = currentUser(session);
        try {
            authService.changePassword(user.getId(), form.getCurrentPassword(), form.getNewPassword());
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
            return "redirect:/password";
        }
        session.removeAttribute(SessionUser.SESSION_KEY);
        return "redirect:/login?changed=1";
    }

    private User currentUser(HttpSession session) {
        SessionUser su = (SessionUser) session.getAttribute(SessionUser.SESSION_KEY);
        return authService.findById(su.id())
                .orElseThrow(() -> new IllegalStateException("登录状态已失效，请重新登录"));
    }

    private String loginError(Model model, String message, String redirect, boolean showRegister) {
        model.addAttribute("picks", productService.listBySortOrder(LOGIN_PICK_LIMIT));
        model.addAttribute(showRegister ? "registerError" : "loginError", message);
        model.addAttribute("redirect", redirect == null ? "" : redirect);
        if (showRegister) {
            model.addAttribute("showRegister", true);
        }
        return "login";
    }

    private static SessionUser toSessionUser(User user) {
        return new SessionUser(user.getId(), user.getUsername(), user.getDisplayName(),
                Integer.valueOf(1).equals(user.getIsAdmin()));
    }

    private static UserProfileView toProfileView(User user) {
        return new UserProfileView(
                user.getId(), user.getUsername(), user.getDisplayName(), user.getEmail(), user.getPhone(),
                Integer.valueOf(1).equals(user.getIsAdmin()) ? "ADMIN" : "CUSTOMER",
                Integer.valueOf(1).equals(user.getStatus()) ? "ENABLED" : "DISABLED",
                user.getCreateAt(),
                avatarText(user.getDisplayName(), user.getUsername()));
    }

    /** 头像首字：昵称优先，空白回落登录名；按 code point 截取，避免 emoji 等代理对被截半 */
    private static String avatarText(String displayName, String username) {
        String name = hasText(displayName) ? displayName.trim() : username;
        if (name == null || name.isBlank()) {
            return "?";
        }
        return new String(Character.toChars(name.codePointAt(0)));
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /** 只允许站内相对路径回跳，防止开放重定向 */
    private static String safeRedirect(String redirect) {
        if (redirect != null && redirect.startsWith("/") && !redirect.startsWith("//")) {
            return redirect;
        }
        return "/home";
    }
}