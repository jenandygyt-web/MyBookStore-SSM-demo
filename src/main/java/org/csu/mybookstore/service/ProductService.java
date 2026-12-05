package org.csu.mybookstore.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.csu.mybookstore.dto.BookView;
import org.csu.mybookstore.entity.Category;
import org.csu.mybookstore.entity.Product;
import org.csu.mybookstore.mapper.ProductMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 商品查询服务：提供前台展示所需的只读商品查询，不涉及 HTTP 与页面逻辑。
 * 返回给页面的都是 BookView：数据库只存 sku/name/author/price/stock/description，
 * 模板需要的 categoryName、tone、rating 等展示字段由 BookView 统一派生。
 */
@Service
public class ProductService {

    /** 只有上架商品（on_sale = 1）对外展示 */
    private static final Integer ON_SALE = 1;

    /** 新品栏目最多展示条数 */
    private static final int MAX_NEW_PRODUCTS = 3;

    /** 精选栏目最多展示条数 */
    private static final int MAX_FEATURED_PRODUCTS = 4;

    private final ProductMapper productMapper;

    private final CategoryService categoryService;

    public ProductService(ProductMapper productMapper, CategoryService categoryService) {
        this.productMapper = productMapper;
        this.categoryService = categoryService;
    }

    /**
     * 查询最近录入的上架商品，最多 3 条。
     * created_at 是商品录入时间，只用于“最近录入”排序，不代表本周销量或首次上架时间；
     * 过滤条件只有 on_sale = 1，不校验库存，上架零库存商品仍可返回。
     * 按 created_at、id 倒序，id 兜底保证同一录入时间下顺序稳定。
     */
    public List<Product> getNewProducts() {
        LambdaQueryWrapper<Product> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Product::getOnSale, ON_SALE)
                .orderByDesc(Product::getCreatedAt)
                .orderByDesc(Product::getId)
                .last("LIMIT " + MAX_NEW_PRODUCTS);
        return productMapper.selectList(wrapper);
    }

    /**
     * 查询精选栏目展示的上架商品，最多 4 条。
     * 顺序完全由人工维护的 sort_order 决定，所有游客看到相同结果，id 兜底保证同序时稳定；
     * 不做个性化推荐、不统计销量、不读取登录态，因此与请求方无关。
     * 只按 on_sale = 1 过滤，不校验库存；与新品栏目相互独立，允许返回相同商品。
     */
    public List<Product> getFeaturedProducts() {
        LambdaQueryWrapper<Product> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Product::getOnSale, ON_SALE)
                .orderByAsc(Product::getSortOrder)
                .orderByAsc(Product::getId)
                .last("LIMIT " + MAX_FEATURED_PRODUCTS);
        return productMapper.selectList(wrapper);
    }

    /** 首页新书上架：按登记时间倒序取上架商品。 */
    public List<BookView> listNewBooks(int limit) {
        LambdaQueryWrapper<Product> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Product::getOnSale, ON_SALE)
                .orderByDesc(Product::getCreatedAt)
                .orderByDesc(Product::getId)
                .last("LIMIT " + limit);
        return toViews(productMapper.selectList(wrapper));
    }

    /**
     * 首页本周热销 / 编辑推荐：product 表没有销量列，
     * 用人工维护的 sort_order 作为热度权重，越小越靠前；id 兜底保证顺序稳定。
     */
    public List<BookView> listBySortOrder(int limit) {
        LambdaQueryWrapper<Product> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Product::getOnSale, ON_SALE)
                .orderByAsc(Product::getSortOrder)
                .orderByAsc(Product::getId)
                .last("LIMIT " + limit);
        return toViews(productMapper.selectList(wrapper));
    }

    /** 首页主推：sort_order 最靠前的一本；库里没有上架商品时返回空。 */
    public Optional<BookView> featuredBook() {
        return listBySortOrder(1).stream().findFirst();
    }

    /**
     * 分类页查询：按分类、关键词、价格区间过滤，并按指定方式排序。
     * 过滤与排序规则集中在这里，Controller 只负责传参。
     */
    public List<BookView> search(String categoryCode, String keyword, String priceRange, String sort) {
        LambdaQueryWrapper<Product> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Product::getOnSale, ON_SALE);

        if (categoryCode != null && !categoryCode.isBlank() && !"all".equals(categoryCode)) {
            Optional<Category> category = categoryService.findByCode(categoryCode);
            if (category.isEmpty()) {
                return List.of();
            }
            wrapper.eq(Product::getCategoryId, category.get().getId());
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(Product::getName, kw).or().like(Product::getAuthor, kw));
        }
        if (priceRange != null && !priceRange.isBlank()) {
            switch (priceRange) {
                case "under50" -> wrapper.lt(Product::getPrice, new BigDecimal("50"));
                case "50to100" -> wrapper.ge(Product::getPrice, new BigDecimal("50"))
                        .le(Product::getPrice, new BigDecimal("100"));
                case "over100" -> wrapper.gt(Product::getPrice, new BigDecimal("100"));
                default -> { }
            }
        }
        switch (sort == null ? "default" : sort) {
            case "price-asc" -> wrapper.orderByAsc(Product::getPrice);
            case "price-desc" -> wrapper.orderByDesc(Product::getPrice);
            default -> wrapper.orderByAsc(Product::getSortOrder).orderByAsc(Product::getId);
        }
        return toViews(productMapper.selectList(wrapper));
    }

    /** 按 sku 查单个上架商品，供详情页使用。 */
    public Optional<BookView> findBySku(String sku) {
        if (sku == null || sku.isBlank()) {
            return Optional.empty();
        }
        LambdaQueryWrapper<Product> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Product::getOnSale, ON_SALE).eq(Product::getSku, sku);
        return productMapper.selectList(wrapper).stream().findFirst().map(this::toView);
    }

    /** 相关推荐：同分类优先，不足时用其他上架商品补齐，排除自身。 */
    public List<BookView> related(BookView book, int limit) {
        return related(book.categoryCode(), book.id(), limit);
    }

    /** 相关推荐（按分类 code 与排除 id），供详情页调用。 */
    public List<BookView> related(String categoryCode, Long excludeId, int limit) {
        Long categoryId = categoryService.findByCode(categoryCode).map(Category::getId).orElse(null);
        LambdaQueryWrapper<Product> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Product::getOnSale, ON_SALE);
        if (excludeId != null) {
            wrapper.ne(Product::getId, excludeId);
        }
        List<Product> all = productMapper.selectList(wrapper);
        List<Product> sameCategory = new ArrayList<>();
        List<Product> others = new ArrayList<>();
        for (Product candidate : all) {
            if (categoryId != null && Objects.equals(candidate.getCategoryId(), categoryId)) {
                sameCategory.add(candidate);
            } else {
                others.add(candidate);
            }
        }
        sameCategory.addAll(others);
        return toViews(sameCategory.stream().limit(limit).toList());
    }

    /** 每个一级分类 code 下的上架商品数量，外加 all 总数，供分类页计数。 */
    public Map<String, Long> countByCategoryCode() {
        Map<Long, String> codeById = new HashMap<>();
        categoryService.listTopCategories()
                .forEach(view -> codeById.put(view.id(), view.code()));

        LambdaQueryWrapper<Product> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Product::getOnSale, ON_SALE);
        Map<String, Long> counts = new HashMap<>();
        long total = 0;
        for (Product product : productMapper.selectList(wrapper)) {
            total++;
            String code = codeById.get(product.getCategoryId());
            if (code != null) {
                counts.merge(code, 1L, Long::sum);
            }
        }
        counts.put("all", total);
        return counts;
    }

    /** 批量装配展示视图：一次取全部分类后在内存里拼装，避免逐条查库。 */
    private List<BookView> toViews(List<Product> products) {
        if (products.isEmpty()) {
            return List.of();
        }
        Set<Long> categoryIds = products.stream()
                .map(Product::getCategoryId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, Category> categories = categoryService.mapByIds(categoryIds);
        return products.stream()
                .map(product -> toView(product, categories))
                .toList();
    }

    private BookView toView(Product product) {
        Long categoryId = product.getCategoryId();
        Map<Long, Category> categories = categoryId == null
                ? Map.of()
                : categoryService.mapByIds(Set.of(categoryId));
        return toView(product, categories);
    }

    private BookView toView(Product product, Map<Long, Category> categories) {
        Category category = categories.get(product.getCategoryId());
        return BookView.of(product,
                category == null ? null : category.getCode(),
                category == null ? null : category.getName());
    }

}