package org.csu.mybookstore.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.csu.mybookstore.entity.CartItem;
import org.csu.mybookstore.entity.Order;
import org.csu.mybookstore.entity.OrderItem;
import org.csu.mybookstore.mapper.CartItemMapper;
import org.csu.mybookstore.mapper.OrderItemMapper;
import org.csu.mybookstore.mapper.OrderMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.NoSuchElementException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * OrderService 管理员操作单元测试：Mockito 模拟三个 Mapper，构造真实 OrderService，
 * 不启动 Spring / Web，也不连接数据库。
 * 重点验证状态机条件 UPDATE 的 0 行语义与管理员取消的回补顺序。
 */
@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderMapper orderMapper;

    @Mock
    private OrderItemMapper orderItemMapper;

    @Mock
    private CartItemMapper cartItemMapper;

    private OrderService orderService;

    /**
     * Lambda 条件查询会即时解析方法引用 -> 列名，需要实体 TableInfo 缓存。
     * 这里只为本测试类补齐必要初始化，不启动完整应用。
     */
    @BeforeAll
    static void initMybatisPlusMetadata() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        GlobalConfig globalConfig = GlobalConfigUtils.defaults();
        GlobalConfigUtils.setGlobalConfig(configuration, globalConfig);
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "");
        TableInfoHelper.initTableInfo(assistant, Order.class);
        TableInfoHelper.initTableInfo(assistant, OrderItem.class);
        TableInfoHelper.initTableInfo(assistant, CartItem.class);
    }

    @BeforeEach
    void setUp() {
        orderService = new OrderService(orderMapper, orderItemMapper, cartItemMapper);
    }

    // ==================== 管理员发货 ====================

    @Test
    @DisplayName("管理员发货：订单不存在抛 NoSuchElementException")
    void adminShip_orderMissing_throwsNoSuchElement() {
        when(orderMapper.selectById(9L)).thenReturn(null);

        assertThatThrownBy(() -> orderService.adminShip(9L))
                .isInstanceOf(NoSuchElementException.class);
        verify(orderMapper, never()).shipIfPaid(any(), any());
    }

    @Test
    @DisplayName("管理员发货：状态不是 PAID（条件 UPDATE 0 行）抛友好异常")
    void adminShip_notPaid_throwsIllegalArgumentException() {
        when(orderMapper.selectById(9L)).thenReturn(new Order());
        when(orderMapper.shipIfPaid(eq(9L), any(LocalDateTime.class))).thenReturn(0);

        assertThatThrownBy(() -> orderService.adminShip(9L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("仅待发货订单可以发货");
    }

    @Test
    @DisplayName("管理员发货：PAID 订单条件 UPDATE 1 行即成功")
    void adminShip_paid_succeeds() {
        when(orderMapper.selectById(9L)).thenReturn(new Order());
        when(orderMapper.shipIfPaid(eq(9L), any(LocalDateTime.class))).thenReturn(1);

        orderService.adminShip(9L);

        verify(orderMapper).shipIfPaid(eq(9L), any(LocalDateTime.class));
    }

    // ==================== 管理员确认完成 ====================

    @Test
    @DisplayName("管理员完成：状态不是 SHIPPED（条件 UPDATE 0 行）抛友好异常")
    void adminComplete_notShipped_throwsIllegalArgumentException() {
        when(orderMapper.selectById(9L)).thenReturn(new Order());
        when(orderMapper.completeIfShipped(eq(9L), any(LocalDateTime.class))).thenReturn(0);

        assertThatThrownBy(() -> orderService.adminComplete(9L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("仅已发货订单可以确认完成");
    }

    // ==================== 管理员取消 ====================

    @Test
    @DisplayName("管理员取消：PENDING_PAYMENT 订单改状态后按 productId 升序回补库存")
    void adminCancel_pending_restoresStockInProductIdOrder() {
        when(orderMapper.selectById(9L)).thenReturn(new Order());
        // Service 信任 SQL 的 orderByAsc(productId)：mock 返回按 productId 升序排好的行
        when(orderItemMapper.selectList(anyWrapper())).thenReturn(List.of(item(9L, 2L, 3), item(9L, 5L, 2)));
        when(orderMapper.cancelIfPendingByAdmin(eq(9L), any(LocalDateTime.class))).thenReturn(1);

        orderService.adminCancel(9L);

        // 回补顺序必须与下单扣减顺序一致（productId 升序），降低并发死锁概率
        InOrder inOrder = inOrder(orderMapper);
        inOrder.verify(orderMapper).restoreStock(eq(2L), eq(3));
        inOrder.verify(orderMapper).restoreStock(eq(5L), eq(2));
    }

    @Test
    @DisplayName("管理员取消：状态已变更（条件 UPDATE 0 行）抛异常且不回补库存")
    void adminCancel_statusChanged_throwsAndSkipsRestore() {
        when(orderMapper.selectById(9L)).thenReturn(new Order());
        when(orderItemMapper.selectList(anyWrapper())).thenReturn(List.of(item(9L, 2L, 1)));
        when(orderMapper.cancelIfPendingByAdmin(eq(9L), any(LocalDateTime.class))).thenReturn(0);

        assertThatThrownBy(() -> orderService.adminCancel(9L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("仅待支付订单可以取消");
        // 防止与用户自行取消并发时库存被重复加回；int 基本类型参数用 anyInt 避免拆箱 NPE
        verify(orderMapper, never()).restoreStock(anyLong(), anyInt());
    }

    // ==================== 管理员详情 ====================

    @Test
    @DisplayName("管理员详情：订单不存在抛 NoSuchElementException")
    void adminDetail_orderMissing_throwsNoSuchElement() {
        when(orderMapper.selectById(9L)).thenReturn(null);

        assertThatThrownBy(() -> orderService.adminDetail(9L))
                .isInstanceOf(NoSuchElementException.class);
    }

    @Test
    @DisplayName("管理员详情：视图金额字段与明细一致（subtotal 现算、shipping 反解）")
    void adminDetail_assemblesViewFromItems() {
        Order order = order(9L, "MB20261208120000000", OrderStatus.PAID, new BigDecimal("45.00"));
        when(orderMapper.selectById(9L)).thenReturn(order);
        when(orderItemMapper.selectList(anyWrapper())).thenReturn(List.of(item(9L, 2L, 3)));

        var view = orderService.adminDetail(9L);

        assertThat(view.orderNo()).isEqualTo("MB20261208120000000");
        assertThat(view.subtotal()).isEqualByComparingTo(new BigDecimal("39.00"));
        assertThat(view.shipping()).isEqualByComparingTo(new BigDecimal("6.00"));
        assertThat(view.totalAmount()).isEqualByComparingTo(new BigDecimal("45.00"));
        assertThat(view.itemCount()).isEqualTo(3);
    }

    /** 匹配任意条件包装器；用泛型方法代替 any(Wrapper.class) 的原始类型写法，避免未检查转换告警。 */
    private static Wrapper<OrderItem> anyWrapper() {
        return any();
    }

    private static Order order(Long id, String orderNo, String status, BigDecimal totalAmount) {
        Order order = new Order();
        order.setId(id);
        order.setOrderNo(orderNo);
        order.setStatus(status);
        order.setTotalAmount(totalAmount);
        order.setCreatedAt(LocalDateTime.now());
        return order;
    }

    private static OrderItem item(Long orderId, Long productId, int quantity) {
        OrderItem item = new OrderItem();
        item.setOrderId(orderId);
        item.setProductId(productId);
        item.setQuantity(quantity);
        item.setUnitPrice(new BigDecimal("13.00"));
        item.setLineAmount(new BigDecimal("13.00").multiply(BigDecimal.valueOf(quantity)));
        return item;
    }
}
