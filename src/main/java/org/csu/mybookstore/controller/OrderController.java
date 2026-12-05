package org.csu.mybookstore.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.csu.mybookstore.dto.CartItemView;
import org.csu.mybookstore.dto.CheckoutForm;
import org.csu.mybookstore.dto.OrderDetailView;
import org.csu.mybookstore.dto.OrderSummaryView;
import org.csu.mybookstore.dto.SessionUser;
import org.csu.mybookstore.entity.Order;
import org.csu.mybookstore.entity.OrderItem;
import org.csu.mybookstore.service.AuthService;
import org.csu.mybookstore.service.CartService;
import org.csu.mybookstore.service.OrderService;
import org.csu.mybookstore.service.OrderStatus;
import org.csu.mybookstore.service.PriceRules;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * 订单控制器：结算、下单、我的订单列表与详情、取消。
 * 全部走 SSR + PRG：POST 成功后一律 redirect，刷新不会重复提交；
 * 未登录跳登录页；订单不存在或不属于当前用户按 404 处理；
 * 业务校验失败用 flash 消息回跳原页面，不暴露裸异常。
 */
@Controller
public class OrderController {

    /** 订单列表状态页签：key 为状态码（all 表示全部），text 为页签文案 */
    private static final List<Map<String, String>> STATUS_TABS = List.of(
            Map.of("key", "all", "text", "全部"),
            Map.of("key", OrderStatus.PENDING_PAYMENT, "text", "待支付"),
            Map.of("key", OrderStatus.PAID, "text", "待发货"),
            Map.of("key", OrderStatus.SHIPPED, "text", "已发货"),
            Map.of("key", OrderStatus.COMPLETED, "text", "已完成"),
            Map.of("key", OrderStatus.CANCELLED, "text", "已取消"));

    private final OrderService orderService;

    private final CartService cartService;

    private final AuthService authService;

    public OrderController(OrderService orderService, CartService cartService, AuthService authService) {
        this.orderService = orderService;
        this.cartService = cartService;
        this.authService = authService;
    }

    @ModelAttribute("year")
    public int year() {
        return java.time.Year.now().getValue();
    }

    /** 顶部购物车角标：与 PageController 同一套口径，未登录为 0。 */
    @ModelAttribute("cartCount")
    public int cartCount(HttpSession session) {
        return cartService.count(currentUserId(session));
    }

    /**
     * 结算页：装购物车明细与金额；收货人/手机号用当前用户资料预填（地址留空，user 表无地址列）。
     * 购物车为空时回购物车页并提示。
     */
    @GetMapping("/checkout")
    public String checkoutPage(HttpSession session, Model model, RedirectAttributes ra) {
        Long userId = currentUserId(session);
        if (userId == null) {
            return "redirect:/login";
        }
        List<CartItemView> lines = cartService.list(userId);
        if (lines.isEmpty()) {
            ra.addFlashAttribute("error", "购物车是空的，先去挑几本书吧");
            return "redirect:/cart";
        }
        if (!model.containsAttribute("form")) {
            // 校验失败回跳时保留用户已填内容（flash 里的 form 优先）；首次进入才用昵称与手机号预填
            CheckoutForm form = new CheckoutForm();
            authService.findById(userId).ifPresent(user -> {
                String displayName = user.getDisplayName();
                form.setReceiverName(displayName != null && !displayName.isBlank()
                        ? displayName.trim() : user.getUsername());
                form.setReceiverPhone(user.getPhone());
            });
            model.addAttribute("form", form);
        }
        BigDecimal subtotal = lines.stream()
                .map(CartItemView::getLineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal shipping = PriceRules.shippingOf(subtotal);
        model.addAttribute("lines", lines);
        model.addAttribute("subtotal", subtotal);
        model.addAttribute("shipping", shipping);
        model.addAttribute("total", subtotal.add(shipping));
        model.addAttribute("itemCount", cartService.count(userId));
        return "checkout";
    }

    /** 提交订单：表单校验失败回结算页保留输入；成功 PRG 到订单详情并带成功提示。 */
    @PostMapping("/checkout")
    public String submit(@Valid @ModelAttribute("form") CheckoutForm form, BindingResult binding,
                         HttpSession session, RedirectAttributes ra) {
        Long userId = currentUserId(session);
        if (userId == null) {
            return "redirect:/login";
        }
        if (binding.hasErrors()) {
            ra.addFlashAttribute("error", binding.getAllErrors().get(0).getDefaultMessage());
            ra.addFlashAttribute("form", form);
            return "redirect:/checkout";
        }
        try {
            Long orderId = orderService.checkout(userId, form);
            ra.addFlashAttribute("msg", "下单成功，请尽快完成支付");
            return "redirect:/orders/" + orderId + "?created=1";
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
            ra.addFlashAttribute("form", form);
            return "redirect:/checkout";
        }
    }

    /** 我的订单列表：服务端按状态筛选 + 分页，每页 5 条。 */
    @GetMapping({"/orders", "/ListOrders.html"})
    public String orders(@RequestParam(value = "status", defaultValue = "all") String status,
                         @RequestParam(value = "page", defaultValue = "1") int page,
                         HttpSession session, Model model) {
        Long userId = currentUserId(session);
        if (userId == null) {
            return "redirect:/login";
        }
        String activeStatus = normalizeStatus(status);
        Page<Order> ordersPage = orderService.page(userId, activeStatus, page);
        model.addAttribute("ordersPage", ordersPage);
        model.addAttribute("summaries", buildSummaries(ordersPage.getRecords()));
        model.addAttribute("activeStatus", activeStatus);
        model.addAttribute("statusTabs", STATUS_TABS);
        return "orders";
    }

    /** 订单详情：归属校验不通过按 404 处理；created=1 时展示下单成功提示。 */
    @GetMapping({"/orders/{id}", "/ViewOrder.html"})
    public String order(@PathVariable(value = "id", required = false) Long id,
                        @RequestParam(value = "created", defaultValue = "false") boolean created,
                        HttpSession session, Model model) {
        Long userId = currentUserId(session);
        if (userId == null) {
            return "redirect:/login";
        }
        if (id == null) {
            return "redirect:/orders";
        }
        try {
            model.addAttribute("order", orderService.detail(userId, id));
            model.addAttribute("created", created);
            return "order";
        } catch (NoSuchElementException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        }
    }

    /** 取消订单：成功回详情页并提示库存已恢复，失败同样回详情页提示原因。 */
    @PostMapping("/orders/{id}/cancel")
    public String cancel(@PathVariable("id") Long id, HttpSession session, RedirectAttributes ra) {
        Long userId = currentUserId(session);
        if (userId == null) {
            return "redirect:/login";
        }
        try {
            orderService.cancel(userId, id);
            ra.addFlashAttribute("msg", "订单已取消，库存已恢复");
        } catch (NoSuchElementException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/orders/" + id;
    }

    /** 模拟支付：成功回详情页并提示；重复支付/已取消等失败同样回详情页提示原因。 */
    @PostMapping("/orders/{id}/pay")
    public String pay(@PathVariable("id") Long id, HttpSession session, RedirectAttributes ra) {
        Long userId = currentUserId(session);
        if (userId == null) {
            return "redirect:/login";
        }
        try {
            orderService.pay(userId, id);
            ra.addFlashAttribute("msg", "支付成功，订单将尽快发货");
        } catch (NoSuchElementException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/orders/" + id;
    }

    /** 读取 Session 中的当前用户，未登录返回 null。 */
    private Long currentUserId(HttpSession session) {
        SessionUser user = (SessionUser) session.getAttribute(SessionUser.SESSION_KEY);
        return user == null ? null : user.id();
    }

    /** 状态参数归一化：空/blank/all/非法值一律按「全部」处理，防手改 URL 报错。 */
    private String normalizeStatus(String status) {
        if (status == null || status.isBlank() || "all".equals(status) || !OrderStatus.isValid(status)) {
            return "all";
        }
        return status;
    }

    /** 列表页摘要组装：批量取明细（避免 N+1），subtotal 现算、shipping 反解。 */
    private List<OrderSummaryView> buildSummaries(List<Order> orders) {
        if (orders.isEmpty()) {
            return List.of();
        }
        Map<Long, List<OrderItem>> itemsByOrder = orderService.itemsOf(
                orders.stream().map(Order::getId).toList());
        return orders.stream().map(order -> {
            List<OrderItem> items = itemsByOrder.getOrDefault(order.getId(), List.of());
            int itemCount = items.stream().mapToInt(OrderItem::getQuantity).sum();
            BigDecimal subtotal = items.stream()
                    .map(OrderItem::getLineAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal shipping = order.getTotalAmount().subtract(subtotal);
            return new OrderSummaryView(
                    order.getId(),
                    order.getOrderNo(),
                    order.getCreatedAt(),
                    order.getStatus(),
                    OrderStatus.textOf(order.getStatus()),
                    itemCount,
                    subtotal,
                    shipping,
                    order.getTotalAmount(),
                    items);
        }).toList();
    }

}
