package org.csu.mybookstore.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 后台看板聚合视图。
 * lowStockProducts / recentOrders 直接用 List&lt;Map&lt;String,Object&gt;&gt;：
 * @Select 返回 Map 时按列别名组装，无需 record 构造器做逐列映射，
 * 新增/删减列只改 SQL，不牵动构造器签名。
 */
public record AdminDashboardView(
        /** 今日订单数（按下单时间，含取消与待支付） */
        long todayOrders,
        /** 今日销售额（已支付及之后状态，COALESCE 兜底不会为 null） */
        BigDecimal todaySales,
        /** 待发货数（status='PAID'） */
        long pendingShipment,
        /** 库存告警商品总数（stock < 10，KPI 卡用全量计数） */
        long lowStockCount,
        /** 各状态订单数：状态 -> 数量，未出现状态在模板按 0 展示 */
        Map<String, Long> statusCounts,
        /** 库存告警商品（stock < 10 升序前 10） */
        List<Map<String, Object>> lowStockProducts,
        /** 最近下单订单（前 5，join user 带用户名） */
        List<Map<String, Object>> recentOrders
) {
}
