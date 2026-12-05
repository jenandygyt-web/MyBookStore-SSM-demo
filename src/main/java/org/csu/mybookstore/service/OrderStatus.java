package org.csu.mybookstore.service;

import java.util.Set;

/**
 * 订单状态常量与展示工具：状态值必须与数据库 order_check_3 CHECK 约束完全一致。
 * PENDING_PAYMENT / CANCELLED 由下单与取消产生，PAID 由模拟支付写入，
 * SHIPPED / COMPLETED 由管理员后台写入。
 */
public final class OrderStatus {

    /** 待支付：下单即生成，可取消 */
    public static final String PENDING_PAYMENT = "PENDING_PAYMENT";

    /** 已支付待发货：M5 模拟支付后写入 */
    public static final String PAID = "PAID";

    /** 已发货：M6 管理员发货后写入 */
    public static final String SHIPPED = "SHIPPED";

    /** 已完成：交易完结 */
    public static final String COMPLETED = "COMPLETED";

    /** 已取消：待支付订单主动取消 */
    public static final String CANCELLED = "CANCELLED";

    private static final Set<String> ALL =
            Set.of(PENDING_PAYMENT, PAID, SHIPPED, COMPLETED, CANCELLED);

    /** 状态中文文案，用于列表与详情页展示。 */
    public static String textOf(String status) {
        if (status == null) {
            return "";
        }
        return switch (status) {
            case PENDING_PAYMENT -> "待支付";
            case PAID -> "待发货";
            case SHIPPED -> "已发货";
            case COMPLETED -> "已完成";
            case CANCELLED -> "已取消";
            default -> status;
        };
    }

    /** 只有待支付订单可以取消。 */
    public static boolean isCancelable(String status) {
        return PENDING_PAYMENT.equals(status);
    }

    /** 只有待支付订单可以发起模拟支付。 */
    public static boolean isPayable(String status) {
        return PENDING_PAYMENT.equals(status);
    }

    /** 是否五个合法状态之一；列表页对非法状态参数按「全部」处理，不抛异常。 */
    public static boolean isValid(String status) {
        return status != null && ALL.contains(status);
    }

    private OrderStatus() {
    }
}
