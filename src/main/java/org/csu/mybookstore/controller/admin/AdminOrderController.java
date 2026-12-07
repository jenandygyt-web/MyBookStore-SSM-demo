package org.csu.mybookstore.controller.admin;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.csu.mybookstore.dto.OrderDetailView;
import org.csu.mybookstore.entity.Order;
import org.csu.mybookstore.entity.User;
import org.csu.mybookstore.service.OrderService;
import org.csu.mybookstore.service.OrderStatus;
import org.csu.mybookstore.service.UserService;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 后台订单管理：列表（筛选 + 分页）、详情、发货、完成、取消。
 * 状态机（PAID→SHIPPED→COMPLETED、PENDING_PAYMENT→CANCELLED）在 OrderService 用条件 UPDATE 一次改状态+时间戳，
 * 本类只做 try-catch → flash 回跳：error.html 只渲染 ${status}/${error} 不渲染 ${message}，直接抛异常用户看不到友好文案。
 * 全部写操作 PRG：POST 无论成败一律 redirect，刷新不会重复提交；行内操作 redirect 保留筛选条件。
 * M5 模拟支付尚未实现（库中不会有 PAID 订单），dev 环境在列表顶部展示提示条，不伪造数据演示。
 */
@Controller
@RequestMapping("/admin/orders")
public class AdminOrderController {

    /** 订单状态页签：key 为状态码（all 表示全部），text 为页签文案 */
    private static final List<Map<String, String>> STATUS_TABS = List.of(
            Map.of("key", "all", "text", "全部"),
            Map.of("key", OrderStatus.PENDING_PAYMENT, "text", "待支付"),
            Map.of("key", OrderStatus.PAID, "text", "待发货"),
            Map.of("key", OrderStatus.SHIPPED, "text", "已发货"),
            Map.of("key", OrderStatus.COMPLETED, "text", "已完成"),
            Map.of("key", OrderStatus.CANCELLED, "text", "已取消"));

    private final OrderService orderService;

    private final UserService userService;

    private final Environment environment;

    public AdminOrderController(OrderService orderService, UserService userService, Environment environment) {
        this.orderService = orderService;
        this.userService = userService;
        this.environment = environment;
    }

    /** 订单列表：keyword/status 筛选 + 分页；下单人批量查一次，模板不再逐行查询。 */
    @GetMapping
    public String list(@RequestParam(value = "keyword", required = false) String keyword,
                       @RequestParam(value = "status", required = false) String status,
                       @RequestParam(value = "page", defaultValue = "1") int page,
                       Model model) {
        Page<Order> result = orderService.adminPage(keyword, status, page);
        Set<Long> userIds = result.getRecords().stream()
                .map(Order::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, User> users = userService.mapByIds(userIds);
        model.addAttribute("page", result);
        model.addAttribute("users", users);
        model.addAttribute("keyword", keyword == null ? "" : keyword);
        model.addAttribute("statusFilter", normalizeStatus(status));
        model.addAttribute("statusTabs", STATUS_TABS);
        model.addAttribute("m5Notice", isDevProfile());
        return "admin/order-list";
    }

    /** 订单详情：管理员可看任意订单；下单人单独查一次展示。 */
    @GetMapping("/{id}")
    public String detail(@PathVariable("id") Long id, Model model) {
        try {
            Order order = orderService.findById(id)
                    .orElseThrow(() -> new NoSuchElementException("订单不存在"));
            OrderDetailView detail = orderService.adminDetail(id);
            model.addAttribute("order", detail);
            model.addAttribute("buyerName", userService.findById(order.getUserId())
                    .map(User::getUsername).orElse("—"));
            model.addAttribute("m5Notice", isDevProfile());
            return "admin/order-detail";
        } catch (NoSuchElementException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        }
    }

    /** 发货：仅待发货（PAID）订单；成功回列表并保留筛选，失败 flash 原因。 */
    @PostMapping("/{id}/ship")
    public String ship(@PathVariable("id") Long id,
                       @RequestParam(value = "keyword", required = false) String keyword,
                       @RequestParam(value = "status", required = false) String status,
                       @RequestParam(value = "page", defaultValue = "1") int page,
                       RedirectAttributes ra) {
        try {
            orderService.adminShip(id);
            ra.addFlashAttribute("msg", "订单已发货");
        } catch (NoSuchElementException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/orders" + listQuery(keyword, status, page);
    }

    /** 确认完成：仅已发货（SHIPPED）订单；成功回列表并保留筛选，失败 flash 原因。 */
    @PostMapping("/{id}/complete")
    public String complete(@PathVariable("id") Long id,
                           @RequestParam(value = "keyword", required = false) String keyword,
                           @RequestParam(value = "status", required = false) String status,
                           @RequestParam(value = "page", defaultValue = "1") int page,
                           RedirectAttributes ra) {
        try {
            orderService.adminComplete(id);
            ra.addFlashAttribute("msg", "订单已完成");
        } catch (NoSuchElementException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/orders" + listQuery(keyword, status, page);
    }

    /** 取消：仅待支付（PENDING_PAYMENT）订单，Service 回补库存；成功回列表并保留筛选。 */
    @PostMapping("/{id}/cancel")
    public String cancel(@PathVariable("id") Long id,
                         @RequestParam(value = "keyword", required = false) String keyword,
                         @RequestParam(value = "status", required = false) String status,
                         @RequestParam(value = "page", defaultValue = "1") int page,
                         RedirectAttributes ra) {
        try {
            orderService.adminCancel(id);
            ra.addFlashAttribute("msg", "订单已取消，库存已恢复");
        } catch (NoSuchElementException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/orders" + listQuery(keyword, status, page);
    }

    /** 列表 redirect 的查询串：按当前筛选条件回跳，null/blank 参数不输出。 */
    private static String listQuery(String keyword, String status, int page) {
        StringBuilder query = new StringBuilder("?page=").append(Math.max(1, page));
        if (keyword != null && !keyword.isBlank()) {
            query.append("&keyword=").append(URLEncoder.encode(keyword.trim(), StandardCharsets.UTF_8));
        }
        if (status != null && !status.isBlank() && !"all".equals(status)) {
            query.append("&status=").append(status);
        }
        return query.toString();
    }

    /** 状态参数归一化：空/blank/all/非法值一律按「全部」处理，防手改 URL 报错。 */
    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank() || "all".equals(status) || !OrderStatus.isValid(status)) {
            return "all";
        }
        return status;
    }

    /** 是否 dev 环境：M5 模拟支付尚未实现，dev 下展示提示条，避免把缺功能演示成故障。 */
    private boolean isDevProfile() {
        return environment.acceptsProfiles(Profiles.of("dev"));
    }
}
