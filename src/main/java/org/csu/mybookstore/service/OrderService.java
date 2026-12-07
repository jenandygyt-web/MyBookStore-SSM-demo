package org.csu.mybookstore.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.csu.mybookstore.dto.CheckoutForm;
import org.csu.mybookstore.dto.CheckoutLine;
import org.csu.mybookstore.dto.OrderDetailView;
import org.csu.mybookstore.entity.CartItem;
import org.csu.mybookstore.entity.Order;
import org.csu.mybookstore.entity.OrderItem;
import org.csu.mybookstore.mapper.CartItemMapper;
import org.csu.mybookstore.mapper.OrderItemMapper;
import org.csu.mybookstore.mapper.OrderMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * 订单服务：下单、取消、列表与详情。
 * - 下单/取消都是多表写操作，整体一个事务，任一步失败全部回滚（不手写补偿代码）；
 * - 扣库存走 OrderMapper 的原子 UPDATE（条件扣减），不采用"先查再改"；
 * - 金额全程 BigDecimal；订单明细用快照字段，下单后商品改名/改价不影响历史订单。
 * 业务校验失败抛 IllegalArgumentException（Controller 转为提示消息），
 * 订单不存在或不属于当前用户抛 NoSuchElementException（Controller 转 404）。
 */
@Service
public class OrderService {

    /** 订单列表每页条数 */
    private static final int PAGE_SIZE = 5;

    /** 后台订单列表每页条数 */
    private static final int ADMIN_PAGE_SIZE = 10;

    private final OrderMapper orderMapper;

    private final OrderItemMapper orderItemMapper;

    private final CartItemMapper cartItemMapper;

    public OrderService(OrderMapper orderMapper, OrderItemMapper orderItemMapper, CartItemMapper cartItemMapper) {
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.cartItemMapper = cartItemMapper;
    }

    /**
     * 下单：读购物车 → 校验 → 算钱 → 插订单 → 扣库存 → 写明细 → 清空购物车。
     * 任一步抛异常，事务整体回滚（订单、已扣库存、已写明细一并撤销）。
     */
    @Transactional(rollbackFor = Exception.class)
    public Long checkout(Long userId, CheckoutForm form) {
        // 1. 一次联表读全购物车（SQL 已按 product_id 升序），事务内不再逐行回查商品；
        //    扣库存也按同一顺序执行，并发下加锁顺序一致，降低死锁概率
        List<CheckoutLine> lines = cartItemMapper.selectCheckoutRows(userId);
        if (lines.isEmpty()) {
            throw new IllegalArgumentException("购物车是空的，先去挑几本书吧");
        }
        for (CheckoutLine line : lines) {
            if (!Integer.valueOf(1).equals(line.getOnSale())) {
                throw new IllegalArgumentException("《" + line.getName() + "》已下架，请先从购物车移除");
            }
            if (line.getQuantity() > line.getStock()) {
                throw new IllegalArgumentException("《" + line.getName() + "》库存不足，当前仅剩 " + line.getStock() + " 件");
            }
        }

        // 2. 算钱：全程 BigDecimal；行小计四舍五入到分，与 order_item「line_amount = unit_price × quantity」的 CHECK 精确相等
        BigDecimal subtotal = BigDecimal.ZERO;
        for (CheckoutLine line : lines) {
            subtotal = subtotal.add(lineAmount(line));
        }
        BigDecimal shipping = PriceRules.shippingOf(subtotal);
        BigDecimal totalAmount = subtotal.add(shipping);

        // 3. 生成订单号并组装订单；payment_* / paid_at / cancelled_at / shipped_at / completed_at
        //    一个都不赋值（保持 NULL），否则触发「PENDING_PAYMENT 时支付字段必须全空」的 CHECK 约束
        Order order = new Order();
        order.setOrderNo(generateOrderNo());
        order.setUserId(userId);
        order.setStatus(OrderStatus.PENDING_PAYMENT);
        order.setTotalAmount(totalAmount);
        // 收货信息先 trim 再入库，满足数据库「trim 后非空」的 CHECK 约束
        order.setReceiverName(form.getReceiverName().trim());
        order.setReceiverPhone(form.getReceiverPhone().trim());
        order.setReceiverAddress(form.getReceiverAddress().trim());

        // 4. 插入订单，拿回自增 id；撞唯一键说明订单号重复（概率极低），直接提示重试
        try {
            orderMapper.insert(order);
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("下单失败，请稍后重试");
        }

        // 5. 逐行原子扣库存：影响行数为 0 说明并发下库存已变，抛异常让事务整体回滚
        for (CheckoutLine line : lines) {
            if (orderMapper.deductStock(line.getProductId(), line.getQuantity()) != 1) {
                throw new IllegalArgumentException("《" + line.getName() + "》库存不足，请调整数量后重试");
            }
        }

        // 6. 批量写订单明细：快照字段冻结下单瞬间的 sku / 名称 / 封面 / 单价
        for (CheckoutLine line : lines) {
            OrderItem item = new OrderItem();
            item.setOrderId(order.getId());
            item.setProductId(line.getProductId());
            item.setSkuSnapshot(line.getSku());
            item.setProductNameSnapshot(line.getName());
            item.setCoverImageSnapshot(line.getCoverImage());
            item.setUnitPrice(line.getPrice());
            item.setQuantity(line.getQuantity());
            item.setLineAmount(lineAmount(line));
            orderItemMapper.insert(item);
        }

        // 7. 清空该用户购物车；失败同样随事务回滚
        cartItemMapper.delete(new LambdaQueryWrapper<CartItem>().eq(CartItem::getUserId, userId));

        return order.getId();
    }

    /**
     * 取消订单：仅本人、仅 PENDING_PAYMENT 状态可取消。
     * 条件 UPDATE 返回 0 时拒绝回补库存，防止并发重复取消导致库存被多加；
     * 回补按 productId 升序执行，与下单时的加锁顺序一致。
     */
    @Transactional(rollbackFor = Exception.class)
    public void cancel(Long userId, Long orderId) {
        Order order = orderMapper.selectOne(new LambdaQueryWrapper<Order>()
                .eq(Order::getId, orderId)
                .eq(Order::getUserId, userId));
        if (order == null) {
            throw new NoSuchElementException("订单不存在");
        }
        if (!OrderStatus.isCancelable(order.getStatus())) {
            throw new IllegalArgumentException("当前订单状态不可取消");
        }
        List<OrderItem> items = orderItemMapper.selectList(new LambdaQueryWrapper<OrderItem>()
                .eq(OrderItem::getOrderId, orderId)
                .orderByAsc(OrderItem::getProductId));
        if (orderMapper.cancelIfPending(orderId, userId, LocalDateTime.now()) != 1) {
            throw new IllegalArgumentException("订单状态已变更，请刷新后重试");
        }
        for (OrderItem item : items) {
            orderMapper.restoreStock(item.getProductId(), item.getQuantity());
        }
    }

    /**
     * 分页查询当前用户的订单，created_at 与 id 双降序保证分页稳定。
     * status 为 null / all / 非法值时一律不加状态条件（按「全部」处理），防止手改 URL 报错。
     */
    public Page<Order> page(Long userId, String status, int pageNo) {
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<Order>()
                .eq(Order::getUserId, userId)
                .orderByDesc(Order::getCreatedAt)
                .orderByDesc(Order::getId);
        if (status != null && !status.isBlank() && !"all".equals(status) && OrderStatus.isValid(status)) {
            wrapper.eq(Order::getStatus, status);
        }
        return orderMapper.selectPage(new Page<>(Math.max(1, pageNo), PAGE_SIZE), wrapper);
    }

    /**
     * 批量取订单明细：一次 in 查询后按 orderId 分组，
     * 列表页避免在循环里逐单查询造成 N+1。
     */
    public Map<Long, List<OrderItem>> itemsOf(List<Long> orderIds) {
        if (orderIds == null || orderIds.isEmpty()) {
            return Map.of();
        }
        return orderItemMapper.selectList(new LambdaQueryWrapper<OrderItem>()
                        .in(OrderItem::getOrderId, orderIds)
                        .orderByAsc(OrderItem::getProductId))
                .stream()
                .collect(Collectors.groupingBy(OrderItem::getOrderId));
    }

    /**
     * 订单详情：归属校验通过后组装视图。
     * subtotal 由明细现算；shipping 用 totalAmount 反解，不复用运费规则（历史订单口径可能调整）。
     */
    public OrderDetailView detail(Long userId, Long orderId) {
        Order order = orderMapper.selectOne(new LambdaQueryWrapper<Order>()
                .eq(Order::getId, orderId)
                .eq(Order::getUserId, userId));
        if (order == null) {
            throw new NoSuchElementException("订单不存在");
        }
        return toDetailView(order);
    }

    /**
     * 订单详情视图组装：前台（带归属）与后台（管理员看任意单）共用同一套字段拼装，
     * 只有查询入口不同，避免两份视图逻辑漂移。
     */
    private OrderDetailView toDetailView(Order order) {
        List<OrderItem> items = itemsOf(List.of(order.getId())).getOrDefault(order.getId(), List.of());
        BigDecimal subtotal = items.stream()
                .map(OrderItem::getLineAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        int itemCount = items.stream().mapToInt(OrderItem::getQuantity).sum();
        return new OrderDetailView(
                order.getId(),
                order.getOrderNo(),
                order.getStatus(),
                OrderStatus.textOf(order.getStatus()),
                stepOf(order.getStatus()),
                order.getCreatedAt(),
                order.getReceiverName(),
                order.getReceiverPhone(),
                order.getReceiverAddress(),
                itemCount,
                subtotal,
                order.getTotalAmount().subtract(subtotal),
                order.getTotalAmount(),
                OrderStatus.isCancelable(order.getStatus()),
                order.getPaymentMethod(),
                order.getPaidAt(),
                order.getCancelledAt(),
                order.getShippedAt(),
                order.getCompletedAt(),
                items);
    }

    // ==================== 后台订单管理 ====================

    /**
     * 后台订单分页：keyword 模糊匹配订单号/收货人/手机号；
     * status 为 null / all / 非法值时一律不加状态条件（按「全部」处理），防手改 URL 报错。
     * 管理员要看全部状态（含 CANCELLED），与前台 page 的差异只在无 user_id 过滤。
     */
    public Page<Order> adminPage(String keyword, String status, int pageNo) {
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<Order>()
                .orderByDesc(Order::getCreatedAt)
                .orderByDesc(Order::getId);
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(Order::getOrderNo, kw)
                    .or().like(Order::getReceiverName, kw)
                    .or().like(Order::getReceiverPhone, kw));
        }
        if (status != null && !status.isBlank() && !"all".equals(status) && OrderStatus.isValid(status)) {
            wrapper.eq(Order::getStatus, status);
        }
        return orderMapper.selectPage(new Page<>(Math.max(1, pageNo), ADMIN_PAGE_SIZE), wrapper);
    }

    /** 按 id 查订单（不做归属过滤），供后台详情页先取 userId 展示下单人。 */
    public Optional<Order> findById(Long orderId) {
        if (orderId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(orderMapper.selectById(orderId));
    }

    /** 管理员订单详情：不带归属过滤，视图组装与前台 detail 共用。 */
    public OrderDetailView adminDetail(Long orderId) {
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new NoSuchElementException("订单不存在");
        }
        return toDetailView(order);
    }

    /** 管理员发货：仅待发货（PAID）订单，条件 UPDATE 一次改状态与发货时间。 */
    public void adminShip(Long orderId) {
        requireOrderExists(orderId);
        if (orderMapper.shipIfPaid(orderId, LocalDateTime.now()) != 1) {
            throw new IllegalArgumentException("仅待发货订单可以发货");
        }
    }

    /** 管理员确认完成：仅已发货（SHIPPED）订单，条件 UPDATE 一次改状态与完成时间。 */
    public void adminComplete(Long orderId) {
        requireOrderExists(orderId);
        if (orderMapper.completeIfShipped(orderId, LocalDateTime.now()) != 1) {
            throw new IllegalArgumentException("仅已发货订单可以确认完成");
        }
    }

    /**
     * 管理员取消：仅待支付（PENDING_PAYMENT）订单。
     * 与前台 cancel 共用回补策略：明细按 productId 升序回补，与下单扣减顺序一致；
     * 条件 UPDATE 返回 0 时拒绝回补，防止与用户自行取消并发时库存被重复加回。
     */
    @Transactional(rollbackFor = Exception.class)
    public void adminCancel(Long orderId) {
        requireOrderExists(orderId);
        List<OrderItem> items = orderItemMapper.selectList(new LambdaQueryWrapper<OrderItem>()
                .eq(OrderItem::getOrderId, orderId)
                .orderByAsc(OrderItem::getProductId));
        if (orderMapper.cancelIfPendingByAdmin(orderId, LocalDateTime.now()) != 1) {
            throw new IllegalArgumentException("仅待支付订单可以取消");
        }
        for (OrderItem item : items) {
            orderMapper.restoreStock(item.getProductId(), item.getQuantity());
        }
    }

    /** 订单必须存在，否则抛 NoSuchElementException（Controller 转 404）。 */
    private void requireOrderExists(Long orderId) {
        if (orderId == null || orderMapper.selectById(orderId) == null) {
            throw new NoSuchElementException("订单不存在");
        }
    }

    /** 行小计 = 单价 × 数量，四舍五入到分（order_item 要求与 unit_price × quantity 精确相等）。 */
    private static BigDecimal lineAmount(CheckoutLine line) {
        return line.getPrice()
                .multiply(BigDecimal.valueOf(line.getQuantity()))
                .setScale(2, RoundingMode.HALF_UP);
    }

    /** 进度步骤：待支付 1、待发货 2、已发货 3、已完成 4；已取消 0（四步全不亮）。 */
    private static int stepOf(String status) {
        if (status == null) {
            return 0;
        }
        return switch (status) {
            case OrderStatus.PENDING_PAYMENT -> 1;
            case OrderStatus.PAID -> 2;
            case OrderStatus.SHIPPED -> 3;
            case OrderStatus.COMPLETED -> 4;
            default -> 0;
        };
    }

    /** 订单号：MB + yyyyMMddHHmmssSSS + 3 位随机数，共 22 位，小于 order_no 的 40 长度。 */
    private static String generateOrderNo() {
        String timestamp = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS").format(LocalDateTime.now());
        return "MB" + timestamp + String.format("%03d", ThreadLocalRandom.current().nextInt(1000));
    }

}
