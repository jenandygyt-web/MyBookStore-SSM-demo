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
     * 条件支付：仅允许本人把 PENDING_PAYMENT 状态的订单改为 PAID。
     * 同时写入支付方式、支付单号与支付时间，满足「PAID 时支付字段必须齐全且 payment_method = MOCK」的 CHECK 约束；
     * 影响行数为 0 表示订单已支付或已取消，调用方据此拒绝重复写入。
     */
    @Update("""
            UPDATE `order`
            SET status = 'PAID', payment_method = 'MOCK', payment_no = #{paymentNo}, paid_at = #{paidAt}
            WHERE id = #{orderId} AND user_id = #{userId} AND status = 'PENDING_PAYMENT'
            """)
    int markPaid(@Param("orderId") Long orderId,
                 @Param("userId") Long userId,
                 @Param("paymentNo") String paymentNo,
                 @Param("paidAt") LocalDateTime paidAt);

}
