package org.csu.mybookstore.controller.admin;

import org.csu.mybookstore.dto.AdminDashboardView;
import org.csu.mybookstore.mapper.AdminDashboardMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 后台管理入口控制器。
 * D1 先只承载 403 提示页：AdminInterceptor 对非管理员 setStatus(403) 后 forward 到这里，
 * 用 @ResponseStatus 把响应状态码固定为 403（若返回 200，D1 验收「HTTP 状态码必须是 403」就失败了）。
 * D2 补充 GET /admin 空壳路由，让后台布局有承载页面可验收；D7 在看板路由装配聚合指标。
 */
@Controller
public class AdminDashboardController {

    /** 库存告警阈值：stock 低于该值的商品计入告警表。 */
    private static final int LOW_STOCK_THRESHOLD = 10;
    /** 看板「库存告警」小表最多展示条数。 */
    private static final int LOW_STOCK_LIMIT = 10;
    /** 看板「最近订单」小表最多展示条数。 */
    private static final int RECENT_ORDER_LIMIT = 5;

    private final AdminDashboardMapper dashboardMapper;

    public AdminDashboardController(AdminDashboardMapper dashboardMapper) {
        this.dashboardMapper = dashboardMapper;
    }

    /** 403 提示页；AdminInterceptor 已对 /admin/forbidden 放行，forward 不会无限递归。 */
    @GetMapping("/admin/forbidden")
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public String forbidden() {
        return "admin/403";
    }

    /**
     * 看板：聚合今日订单/销售额/待发货/状态分布/库存告警/最近订单。
     * 「今日」起点在 Java 侧计算后传参，避免依赖数据库 CURDATE() 的时区口径。
     */
    @GetMapping("/admin")
    public String dashboard(Model model) {
        LocalDateTime startOfToday = LocalDate.now().atStartOfDay();
        model.addAttribute("view", new AdminDashboardView(
                dashboardMapper.countTodayOrders(startOfToday),
                dashboardMapper.sumTodaySales(startOfToday),
                dashboardMapper.countPaid(),
                dashboardMapper.countLowStock(LOW_STOCK_THRESHOLD),
                toStatusCounts(dashboardMapper.countByStatus()),
                dashboardMapper.listLowStock(LOW_STOCK_THRESHOLD, LOW_STOCK_LIMIT),
                dashboardMapper.listRecentOrders(RECENT_ORDER_LIMIT)
        ));
        return "admin/dashboard";
    }

    /** GROUP BY 原始行转 Map<状态, 数量>：模板按状态取值，未出现的状态自然显示 0。 */
    private static Map<String, Long> toStatusCounts(List<Map<String, Object>> rows) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            counts.put(String.valueOf(row.get("status")), ((Number) row.get("cnt")).longValue());
        }
        return counts;
    }
}
