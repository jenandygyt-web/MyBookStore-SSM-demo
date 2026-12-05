package org.csu.mybookstore.mapper;

import org.csu.mybookstore.entity.Category;
import org.csu.mybookstore.entity.Product;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CategoryMapper / ProductMapper 连接真实 MySQL 教学库的集成测试。
 * 数据来源为 sql/seed-data.sql 固定种子数据，全程只读：
 * 只调用 BaseMapper.selectById，不写库、不执行初始化脚本、不经 JdbcTemplate 二次查库。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("dev")
class CategoryProductMapperIntegrationTest {

    /** 一级分类 lit（文学小说） */
    private static final Long CATEGORY_ID = 1L;

    /** 商品 BK-001《活着》，归属一级分类 lit */
    private static final Long PRODUCT_ID = 1L;

    @Autowired
    private CategoryMapper categoryMapper;

    @Autowired
    private ProductMapper productMapper;

    @Test
    @DisplayName("selectById 读取分类时应正确映射排序与时间字段")
    void selectById_category_mapsFieldsAndTimestamps() {
        Category category = categoryMapper.selectById(CATEGORY_ID);

        assertThat(category).isNotNull();
        assertThat(category.getId()).isEqualTo(CATEGORY_ID);
        assertThat(category.getCode()).isEqualTo("lit");
        assertThat(category.getName()).isEqualTo("文学小说");
        assertThat(category.getSortOrder()).isEqualTo(1);
        // 种子分类均为一级分类：无上级，parent_key 写入 NULL
        assertThat(category.getParentId()).isNull();
        assertThat(category.getParentKey()).isNull();
        // DATETIME 映射为 LocalDateTime
        assertThat(category.getCreatedAt()).isNotNull();
        assertThat(category.getUpdatedAt()).isNotNull();
        assertThat(category.getUpdatedAt()).isAfterOrEqualTo(category.getCreatedAt());
    }

    @Test
    @DisplayName("selectById 读取商品时应正确映射 BigDecimal 价格、库存、上下架与时间字段")
    void selectById_product_mapsPriceStockOnSaleAndTimestamps() {
        Product product = productMapper.selectById(PRODUCT_ID);

        assertThat(product).isNotNull();
        assertThat(product.getId()).isEqualTo(PRODUCT_ID);
        assertThat(product.getSku()).isEqualTo("BK-001");
        assertThat(product.getName()).isEqualTo("活着");
        assertThat(product.getCategoryId()).isEqualTo(CATEGORY_ID);
        // 种子数据的封面指向 static/images/books/<sku>/cover.jpg
        assertThat(product.getCoverImage()).isEqualTo("images/books/BK-001/cover.jpg");
        // DECIMAL(10,2) 应保留两位小数精度，而不是 double 近似值
        assertThat(product.getPrice()).isEqualByComparingTo(new BigDecimal("28.00"));
        assertThat(product.getPrice().scale()).isEqualTo(2);
        assertThat(product.getStock()).isEqualTo(126);
        assertThat(product.getOnSale()).isEqualTo(1);
        assertThat(product.getSortOrder()).isEqualTo(1);
        assertThat(product.getCreatedAt()).isNotNull();
        assertThat(product.getUpdatedAt()).isNotNull();
        assertThat(product.getUpdatedAt()).isAfterOrEqualTo(product.getCreatedAt());

        // 商品归属的分类必须存在且编码一致
        Category category = categoryMapper.selectById(product.getCategoryId());
        assertThat(category).isNotNull();
        assertThat(category.getCode()).isEqualTo("lit");
    }
}