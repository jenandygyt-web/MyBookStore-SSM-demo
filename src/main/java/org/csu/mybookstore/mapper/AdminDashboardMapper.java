package org.csu.mybookstore.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 后台看板聚合查询。只读统计，不继承 BaseMapper（无对应实体生命周期，避免引入无关 CRUD）。
 * 「今日」边界统一由 Java 侧 LocalDateTime 传参（应用时区），不用 CURDATE()：
 * 数据库时区/应用时区若不一致，SQL 内置函数会算错「今天」，传参则口径单一可控。
 * 金额与计数用 COALESCE 兜底：M5 模拟支付尚未接入时库里没有已支付订单，直接 SUM 会返回 NULL，
 * 模板渲染 ¥0.00 比空值更明确。
 */
@Mapper
public interface AdminDashboardMapper {

    /** 今日订单数：按下单时间（created_at）统计，含取消与待支付。 */
    @Select("""
            SELECT COUNT(*)
            FROM `order`
            WHERE created_at >= #{start}
            """)
    long countTodayOrders(@Param("start") LocalDateTime start);

    /**
     * 今日销售额：只计入已支付及之后状态（PAID/SHIPPED/COMPLETED）的订单，
     * 待支付未产生资金流入、已取消不计，避免虚增经营数字。
     */
    @Select("""
            SELECT COALESCE(SUM(total_amount), 0)
            FROM `order`
            WHERE created_at >= #{start}
              AND status IN ('PAID', 'SHIPPED', 'COMPLETED')
            """)
    BigDecimal sumTodaySales(@Param("start") LocalDateTime start);

    /** 待发货数：status='PAID' 的订单数，即已支付等待发货的量。 */
    @Select("""
            SELECT COUNT(*)
            FROM `order`
            WHERE status = 'PAID'
            """)
    long countPaid();

    /** 各状态订单数：GROUP BY 原始行，Controller 转成 Map<状态, 数量> 供模板按状态取值。 */
    @Select("""
            SELECT status AS status, COUNT(*) AS cnt
            FROM `order`
            GROUP BY status
            """)
    List<Map<String, Object>> countByStatus();

    /** 库存告警：低于阈值的商品按库存升序取前 limit 条，最少库存的排最前。 */
    @Select("""
            SELECT id AS productId, name AS name, sku AS sku, stock AS stock
            FROM product
            WHERE stock < #{threshold}
            ORDER BY stock ASC, id ASC
            LIMIT #{limit}
            """)
    List<Map<String, Object>> listLowStock(@Param("threshold") int threshold, @Param("limit") int limit);

    /** 库存告警商品总数：KPI 卡显示全量计数，不能拿上面 LIMIT 列表的条数充数（超过 limit 会少算）。 */
    @Select("""
            SELECT COUNT(*)
            FROM product
            WHERE stock < #{threshold}
            """)
    long countLowStock(@Param("threshold") int threshold);

    /** 最近下单的订单：LEFT JOIN user 取用户名（用户被删时订单仍可显示），按下单时间倒序。 */
    @Select("""
            SELECT o.id AS orderId, o.order_no AS orderNo, o.total_amount AS total, o.status AS status,
                   o.created_at AS createdAt, u.username AS username
            FROM `order` o
            LEFT JOIN user u ON u.id = o.user_id
            ORDER BY o.created_at DESC, o.id DESC
            LIMIT #{limit}
            """)
    List<Map<String, Object>> listRecentOrders(@Param("limit") int limit);
}
