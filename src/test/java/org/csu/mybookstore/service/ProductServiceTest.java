package org.csu.mybookstore.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.csu.mybookstore.dto.ProductForm;
import org.csu.mybookstore.entity.CartItem;
import org.csu.mybookstore.entity.Category;
import org.csu.mybookstore.entity.OrderItem;
import org.csu.mybookstore.entity.Product;
import org.csu.mybookstore.mapper.CartItemMapper;
import org.csu.mybookstore.mapper.OrderItemMapper;
import org.csu.mybookstore.mapper.ProductMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ProductService 纯单元测试：Mockito 模拟 ProductMapper，构造真实 ProductService，
 * 不启动 Spring / Web，也不连接数据库。
 */
@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    private ProductMapper productMapper;

    /** 删除前置校验用：order_item / cart_item 外键引用计数 */
    @Mock
    private OrderItemMapper orderItemMapper;

    @Mock
    private CartItemMapper cartItemMapper;

    /** 首页装配 BookView 时会用分类信息补齐 categoryName，本类只验证商品侧查询，这里给空实现 */
    @Mock
    private CategoryService categoryService;

    private ProductService productService;

    /**
     * Lambda 条件查询会即时解析方法引用 -> 列名，需要 Product 的 TableInfo 缓存。
     * 删除校验还会对 OrderItem / CartItem 做 Lambda 查询，一并初始化。
     * 这里只为本测试类补齐必要初始化，不启动完整应用。
     */
    @BeforeAll
    static void initMybatisPlusMetadata() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        GlobalConfig globalConfig = GlobalConfigUtils.defaults();
        GlobalConfigUtils.setGlobalConfig(configuration, globalConfig);
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "");
        TableInfoHelper.initTableInfo(assistant, Product.class);
        TableInfoHelper.initTableInfo(assistant, OrderItem.class);
        TableInfoHelper.initTableInfo(assistant, CartItem.class);
    }

    @BeforeEach
    void setUp() {
        productService = new ProductService(productMapper, categoryService, orderItemMapper, cartItemMapper);
    }

    @Test
    @DisplayName("只按上架标记过滤（on_sale = 1），按 create_at、id 倒序并限制 3 条，不校验库存")
    void getNewProducts_queriesOnSaleProductsOrderedByCreatedAtAndIdWithLimit() {
        when(productMapper.selectList(anyWrapper())).thenReturn(List.of());

        productService.getNewProducts();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<Product>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(productMapper).selectList(captor.capture());
        Wrapper<Product> wrapper = captor.getValue();

        String sqlSegment = wrapper.getSqlSegment();
        // 过滤条件只有上架状态；零库存商品也要能展示，因此不能出现库存条件
        assertThat(sqlSegment).contains("on_sale =").doesNotContain("stock");
        assertThat(((AbstractWrapper<?, ?, ?>) wrapper).getParamNameValuePairs()).containsValue(1);
        // 先按录入时间倒序，同一时间再按 id 倒序，最后限制 3 条
        assertThat(sqlSegment).contains("create_at DESC").contains("id DESC").contains("LIMIT 3");
        assertThat(sqlSegment.indexOf("create_at DESC")).isLessThan(sqlSegment.indexOf("id DESC"));
    }

    @Test
    @DisplayName("上架零库存商品仍会返回，且保持 Mapper 返回顺序")
    void getNewProducts_includesOnSaleProductWithZeroStock() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 28, 10, 0);
        when(productMapper.selectList(anyWrapper())).thenReturn(List.of(
                product(3L, "最新录入的书", new BigDecimal("39.00"), 0, now),
                product(2L, "第二新的书", new BigDecimal("49.00"), 8, now.minusDays(1)),
                product(1L, "第三新的书", new BigDecimal("59.00"), 5, now.minusDays(2))));

        List<Product> products = productService.getNewProducts();

        assertThat(products).hasSize(3);
        assertThat(products).extracting(Product::getId).containsExactly(3L, 2L, 1L);
        assertThat(products.get(0).getStock()).isZero();
    }

    @Test
    @DisplayName("没有上架商品时返回空列表")
    void getNewProducts_noOnSaleProduct_returnsEmptyList() {
        when(productMapper.selectList(anyWrapper())).thenReturn(List.of());

        assertThat(productService.getNewProducts()).isEmpty();
    }

    @Test
    @DisplayName("Mapper 抛出 DataAccessResourceFailureException 时应继续抛出同一个异常")
    void getNewProducts_whenMapperThrows_propagatesSameException() {
        DataAccessResourceFailureException failure =
                new DataAccessResourceFailureException("db unavailable");
        when(productMapper.selectList(anyWrapper())).thenThrow(failure);

        assertThatThrownBy(() -> productService.getNewProducts())
                .isInstanceOf(DataAccessResourceFailureException.class)
                .isSameAs(failure);
    }

    /**
     * 匹配任意条件包装器；用泛型方法代替 any(Wrapper.class) 的原始类型写法，避免未检查转换告警。
     */
    private static Wrapper<Product> anyWrapper() {
        return any();
    }

    /** 删除校验里对 order_item / cart_item 的计数查询：同样匹配任意包装器。 */
    private static Wrapper<OrderItem> anyOrderItemWrapper() {
        return any();
    }

    private static Wrapper<CartItem> anyCartItemWrapper() {
        return any();
    }

    /** 新增表单：id/version 为 null（新增场景），挂二级分类。 */
    private static ProductForm form(String sku, Long categoryId) {
        return new ProductForm(null, sku, "测试书", "测试作者", categoryId,
                new BigDecimal("39.00"), 10, "", "", 1, 0, null);
    }

    // ==================== 后台商品管理 ====================

    @Test
    @DisplayName("新增商品：SKU 已存在时抛友好异常，不执行 insert")
    void create_duplicateSku_throwsIllegalArgumentException() {
        when(productMapper.selectCount(anyWrapper())).thenReturn(1L);

        assertThatThrownBy(() -> productService.create(form("BK-001", 2L)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("该 SKU 已存在");
        verify(productMapper, never()).insert(any(Product.class));
    }

    @Test
    @DisplayName("新增商品：挂一级分类被拒绝，不执行 insert")
    void create_topLevelCategory_throwsIllegalArgumentException() {
        when(productMapper.selectCount(anyWrapper())).thenReturn(0L);
        Category top = new Category();
        top.setId(1L);
        top.setParentId(null);
        when(categoryService.findById(1L)).thenReturn(Optional.of(top));

        assertThatThrownBy(() -> productService.create(form("BK-101", 1L)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("请选择二级分类");
        verify(productMapper, never()).insert(any(Product.class));
    }

    @Test
    @DisplayName("新增商品：挂二级分类成功，onSale 缺省上架、version 初始为 0")
    void create_secondLevelCategory_insertsProductWithDefaults() {
        when(productMapper.selectCount(anyWrapper())).thenReturn(0L);
        Category child = new Category();
        child.setId(2L);
        child.setParentId(1L);
        when(categoryService.findById(2L)).thenReturn(Optional.of(child));

        productService.create(form("BK-101", 2L));

        ArgumentCaptor<Product> captor = ArgumentCaptor.forClass(Product.class);
        verify(productMapper).insert(captor.capture());
        Product saved = captor.getValue();
        assertThat(saved.getSku()).isEqualTo("BK-101");
        assertThat(saved.getCategoryId()).isEqualTo(2L);
        assertThat(saved.getOnSale()).isEqualTo(1);
        assertThat(saved.getVersion()).isZero();
    }

    @Test
    @DisplayName("编辑商品：乐观锁 version 不匹配（影响行数 0）抛友好异常")
    void update_versionMismatch_throwsIllegalArgumentException() {
        Product existing = new Product();
        existing.setId(9L);
        when(productMapper.selectById(9L)).thenReturn(existing);
        Category child = new Category();
        child.setId(2L);
        child.setParentId(1L);
        when(categoryService.findById(2L)).thenReturn(Optional.of(child));
        when(productMapper.updateWithVersion(any())).thenReturn(0);

        ProductForm base = form("BK-101", 2L);
        // 表单回传旧 version（如 2），但库里已被推进，Service 应拒绝
        ProductForm stale = new ProductForm(9L, base.sku(), base.name(), base.author(),
                base.categoryId(), base.price(), base.stock(), base.description(),
                base.coverImage(), base.onSale(), base.sortOrder(), 2L);
        assertThatThrownBy(() -> productService.update(stale))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("该商品已被其他操作修改，请刷新后重试");
    }

    @Test
    @DisplayName("删除商品：有订单引用时降级为下架，不物理删除")
    void delete_withOrderReference_downgradesToOffSale() {
        Product existing = new Product();
        existing.setId(9L);
        when(productMapper.selectById(9L)).thenReturn(existing);
        when(orderItemMapper.selectCount(anyOrderItemWrapper())).thenReturn(1L);
        when(cartItemMapper.selectCount(anyCartItemWrapper())).thenReturn(0L);

        boolean deleted = productService.delete(9L);

        assertThat(deleted).isFalse();
        verify(productMapper).toggleOnSale(eq(9L), eq(0), any(LocalDateTime.class));
        verify(productMapper, never()).deleteById(any(Serializable.class));
    }

    @Test
    @DisplayName("删除商品：无任何引用时物理删除")
    void delete_withoutReferences_deletesProduct() {
        when(productMapper.selectById(9L)).thenReturn(new Product());
        when(orderItemMapper.selectCount(anyOrderItemWrapper())).thenReturn(0L);
        when(cartItemMapper.selectCount(anyCartItemWrapper())).thenReturn(0L);

        boolean deleted = productService.delete(9L);

        assertThat(deleted).isTrue();
        // BaseMapper 同时有 deleteById(Serializable) 与 deleteById(T) 重载，显式 cast 消除歧义
        verify(productMapper).deleteById((Serializable) 9L);
        verify(productMapper, never()).toggleOnSale(any(), any(), any());
    }

    @Test
    @DisplayName("改库存：负库存被拒绝，不执行 UPDATE")
    void updateStock_negative_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> productService.updateStock(9L, -1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("库存不能小于 0");
        verify(productMapper, never()).updateStock(any(), any(), any());
    }

    private static Product product(Long id, String name, BigDecimal price, Integer stock, LocalDateTime createdAt) {
        Product product = new Product();
        product.setId(id);
        product.setName(name);
        product.setPrice(price);
        product.setStock(stock);
        product.setCreatedAt(createdAt);
        return product;
    }
}