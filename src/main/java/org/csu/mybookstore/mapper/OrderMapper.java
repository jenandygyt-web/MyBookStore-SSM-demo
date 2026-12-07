package org.csu.mybookstore.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;
import org.csu.mybookstore.entity.Order;

import java.time.LocalDateTime;

/**
 * 订单 Mapper：通用 CRUD 继承 BaseMapper&lt;Order&gt;；
 * 库存扣减/回补与条件取消走自定义 SQL。
 * 手写 SQL 引用订单表必须加反引号（`order` 是 MySQL 保留字）。
 */
@Mapper
public interface OrderMapper extends BaseMapper<Order> {

    /**
     * 原子扣库存：一条 UPDATE 同时校验上架状态与库存余量，不做"先查再改"，避免并发下的竞态窗口。
     * 影响行数为 0 表示商品已下架或库存不足，调用方抛异常让事务整体回滚。
     */
    @Update("""
            UPDATE product
            SET stock = stock - #{quantity}, version = version + 1
            WHERE id = #{productId} AND on_sale = 1 AND stock >= #{quantity}
            """)
    int deductStock(@Param("productId") Long productId, @Param("quantity") int quantity);

    /** 回补库存：取消订单时恢复，version 同步递增，保持乐观锁口径一致。 */
    @Update("""
            UPDATE product
            SET stock = stock + #{quantity}, version = version + 1
            WHERE id = #{productId}
            """)
    int restoreStock(@Param("productId") Long productId, @Param("quantity") int quantity);

    /**
     * 条件取消：仅允许本人把 PENDING_PAYMENT 状态的订单改为 CANCELLED。
     * 并发下第二次调用影响行数为 0，调用方据此拒绝回补库存，防止库存被重复加回。
     */
    @Update("""
            UPDATE `order`
            SET status = 'CANCELLED', cancelled_at = #{cancelledAt}
            WHERE id = #{orderId} AND user_id = #{userId} AND status = 'PENDING_PAYMENT'
            """)
    int cancelIfPending(@Param("orderId") Long orderId,
                        @Param("userId") Long userId,
                        @Param("cancelledAt") LocalDateTime cancelledAt);

    /**
     * 管理员发货：仅 PAID → SHIPPED，shipped_at 一次写入。
     * PAID 订单的 payment 三字段已由 M5 支付写入（order_check_4），这里只改状态与发货时间，
     * order_check_6 要求 SHIPPED 必带 shipped_at、order_check_8 要求 shipped_at >= paid_at，一条 UPDATE 同时满足。
     */
    @Update("""
            UPDATE `order`
            SET status = 'SHIPPED', shipped_at = #{shippedAt}
            WHERE id = #{orderId} AND status = 'PAID'
            """)
    int shipIfPaid(@Param("orderId") Long orderId, @Param("shippedAt") LocalDateTime shippedAt);

    /**
     * 管理员确认完成：仅 SHIPPED → COMPLETED，completed_at 一次写入。
     * order_check_7 要求 COMPLETED 必带 completed_at、order_check_8 要求 completed_at >= shipped_at，同一条 UPDATE 满足。
     */
    @Update("""
            UPDATE `order`
            SET status = 'COMPLETED', completed_at = #{completedAt}
            WHERE id = #{orderId} AND status = 'SHIPPED'
            """)
    int completeIfShipped(@Param("orderId") Long orderId, @Param("completedAt") LocalDateTime completedAt);

    /**
     * 管理员取消：仅 PENDING_PAYMENT → CANCELLED，cancelled_at 一次写入，不限下单人（与前台 cancelIfPending 的区别）。
     * PENDING_PAYMENT 的 payment 三字段本就为 NULL，转 CANCELLED 不触碰 order_check_4；
     * 影响行数 0 时调用方不回补库存，防止与用户自行取消并发时库存被重复加回。
     */
    @Update("""
            UPDATE `order`
            SET status = 'CANCELLED', cancelled_at = #{cancelledAt}
            WHERE id = #{orderId} AND status = 'PENDING_PAYMENT'
            """)
    int cancelIfPendingByAdmin(@Param("orderId") Long orderId, @Param("cancelledAt") LocalDateTime cancelledAt);

}
