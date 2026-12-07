package org.csu.mybookstore.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.csu.mybookstore.dto.BookView;
import org.csu.mybookstore.dto.ProductForm;
import org.csu.mybookstore.entity.CartItem;
import org.csu.mybookstore.entity.Category;
import org.csu.mybookstore.entity.OrderItem;
import org.csu.mybookstore.entity.Product;
import org.csu.mybookstore.mapper.CartItemMapper;
import org.csu.mybookstore.mapper.OrderItemMapper;
import org.csu.mybookstore.mapper.ProductMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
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

    /** 后台商品列表每页条数 */
    private static final int ADMIN_PAGE_SIZE = 10;

    /** 封面缺省占位图，与 product 表 cover_image 列的 DEFAULT 值一致 */
    private static final String DEFAULT_COVER = "images/logo.png";

    private final ProductMapper productMapper;

    private final CategoryService categoryService;

    /** 删除前置校验用：product 被 order_item / cart_item 外键 RESTRICT 引用时不能物理删除 */
    private final OrderItemMapper orderItemMapper;

    private final CartItemMapper cartItemMapper;

    public ProductService(ProductMapper productMapper, CategoryService categoryService,
                          OrderItemMapper orderItemMapper, CartItemMapper cartItemMapper) {
        this.productMapper = productMapper;
        this.categoryService = categoryService;
        this.orderItemMapper = orderItemMapper;
        this.cartItemMapper = cartItemMapper;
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

    /**
     * 按分类统计商品数（含下架商品），供后台分类列表展示「商品数」列。
     * 一次 GROUP BY 查全，不在分类循环里逐类 count。
     */
    public Map<Long, Long> countByCategoryId() {
        List<Map<String, Object>> rows = productMapper.selectMaps(new QueryWrapper<Product>()
                .select("category_id", "COUNT(*) AS cnt")
                .groupBy("category_id"));
        Map<Long, Long> counts = new HashMap<>();
        for (Map<String, Object> row : rows) {
            Object key = row.get("category_id");
            Object value = row.get("cnt");
            if (key instanceof Number k && value instanceof Number v) {
                counts.put(k.longValue(), v.longValue());
            }
        }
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

    // ==================== 后台商品管理 ====================

    /**
     * 后台商品分页：keyword 模糊匹配书名/作者/SKU；
     * categoryId 精确匹配（筛选下拉里一级分类也是可选值，选中即精确匹配该一级）；
     * onSale 为 null 表示不过滤。列表要展示下架商品，因此不加 on_sale = 1 条件。
     * 按 update_at、id 双倒序保证分页顺序稳定。
     */
    public Page<Product> pageAdmin(String keyword, Long categoryId, Integer onSale, int pageNo) {
        LambdaQueryWrapper<Product> wrapper = new LambdaQueryWrapper<Product>()
                .orderByDesc(Product::getUpdatedAt)
                .orderByDesc(Product::getId);
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(Product::getName, kw)
                    .or().like(Product::getAuthor, kw)
                    .or().like(Product::getSku, kw));
        }
        if (categoryId != null) {
            wrapper.eq(Product::getCategoryId, categoryId);
        }
        if (onSale != null) {
            wrapper.eq(Product::getOnSale, onSale);
        }
        return productMapper.selectPage(new Page<>(Math.max(1, pageNo), ADMIN_PAGE_SIZE), wrapper);
    }

    /** 按 id 查商品（含下架商品），供后台编辑表单使用。 */
    public Optional<Product> findById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(productMapper.selectById(id));
    }

    /**
     * 新增商品：SKU 先查一次给友好文案，并发撞唯一键时由 Controller 兜底 DuplicateKeyException；
     * 分类必须存在且是二级分类；封面为空回填占位图；onSale 缺省上架。
     */
    public Long create(ProductForm form) {
        String sku = form.sku().trim();
        ensureSkuUnique(sku);
        Category category = requireSecondLevel(form.categoryId());
        Product product = new Product();
        product.setSku(sku);
        product.setCategoryId(category.getId());
        product.setName(form.name().trim());
        product.setAuthor(form.author().trim());
        product.setPrice(form.price());
        product.setStock(form.stock());
        product.setDescription(normalizeText(form.description()));
        product.setCoverImage(normalizeText(form.coverImage()) == null ? DEFAULT_COVER : form.coverImage().trim());
        product.setOnSale(form.onSale() == null ? 1 : form.onSale());
        product.setSortOrder(form.sortOrder() == null ? 0 : form.sortOrder());
        // 乐观锁初始版本：DB 列 DEFAULT 0，这里显式写 0 保持口径一致
        product.setVersion(0L);
        productMapper.insert(product);
        return product.getId();
    }

    /**
     * 编辑商品：乐观锁条件 UPDATE，影响行数 0 表示 version 已被其它操作推进。
     * sku 创建后不可改：表单只读、SQL 不更新、这里直接忽略传入值。
     */
    public void update(ProductForm form) {
        if (form.id() == null) {
            throw new IllegalArgumentException("商品不存在");
        }
        Product existing = productMapper.selectById(form.id());
        if (existing == null) {
            throw new IllegalArgumentException("商品不存在");
        }
        Category category = requireSecondLevel(form.categoryId());
        Product product = new Product();
        product.setId(form.id());
        product.setCategoryId(category.getId());
        product.setName(form.name().trim());
        product.setAuthor(form.author().trim());
        product.setPrice(form.price());
        product.setStock(form.stock());
        product.setDescription(normalizeText(form.description()));
        product.setCoverImage(normalizeText(form.coverImage()) == null ? DEFAULT_COVER : form.coverImage().trim());
        product.setOnSale(form.onSale() == null ? 1 : form.onSale());
        product.setSortOrder(form.sortOrder() == null ? 0 : form.sortOrder());
        product.setVersion(form.version());
        product.setUpdatedAt(LocalDateTime.now());
        if (productMapper.updateWithVersion(product) == 0) {
            throw new IllegalArgumentException("该商品已被其他操作修改，请刷新后重试");
        }
    }

    /** 上下架：一条 UPDATE 直接改 on_sale，version 同步 +1 保持乐观锁口径。 */
    public void toggleOnSale(Long id, boolean onSale) {
        requireExists(id);
        productMapper.toggleOnSale(id, onSale ? 1 : 0, LocalDateTime.now());
    }

    /** 改库存：stock 必须 >= 0（product_check_4），一条 UPDATE 并 version +1。 */
    public void updateStock(Long id, int stock) {
        if (stock < 0) {
            throw new IllegalArgumentException("库存不能小于 0");
        }
        requireExists(id);
        productMapper.updateStock(id, stock, LocalDateTime.now());
    }

    /**
     * 删除商品：product 被 order_item / cart_item 外键 ON DELETE RESTRICT 引用时物理删除会失败。
     * 语义定为：有任何引用 → 降级为下架并提示，不物理删除；无引用才真删。
     * 并发窗口下新插入的引用导致外键冲突由 Controller catch DataIntegrityViolationException 兜底。
     * 返回 true 表示已物理删除，false 表示降级为下架。
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean delete(Long id) {
        requireExists(id);
        long orderRefs = orderItemMapper.selectCount(
                new LambdaQueryWrapper<OrderItem>().eq(OrderItem::getProductId, id));
        long cartRefs = cartItemMapper.selectCount(
                new LambdaQueryWrapper<CartItem>().eq(CartItem::getProductId, id));
        if (orderRefs > 0 || cartRefs > 0) {
            productMapper.toggleOnSale(id, 0, LocalDateTime.now());
            return false;
        }
        productMapper.deleteById(id);
        return true;
    }

    /** 商品必须存在，否则抛出带友好文案的异常。 */
    private void requireExists(Long id) {
        if (id == null || productMapper.selectById(id) == null) {
            throw new IllegalArgumentException("商品不存在");
        }
    }

    /** SKU 全局唯一：先查一次给出友好文案，并发窗口下的撞键由 Controller 兜底。 */
    private void ensureSkuUnique(String sku) {
        if (productMapper.selectCount(
                new LambdaQueryWrapper<Product>().eq(Product::getSku, sku)) > 0) {
            throw new IllegalArgumentException("该 SKU 已存在");
        }
    }

    /** 分类必须存在且是二级分类：一级分类只有父级语义，商品只能挂在叶子层。 */
    private Category requireSecondLevel(Long categoryId) {
        if (categoryId == null) {
            throw new IllegalArgumentException("请选择二级分类");
        }
        Category category = categoryService.findById(categoryId)
                .orElseThrow(() -> new IllegalArgumentException("请选择二级分类"));
        if (category.getParentId() == null) {
            throw new IllegalArgumentException("请选择二级分类");
        }
        return category;
    }

    /** 把空串规整为 null，避免简介/封面存进空白字符串。 */
    private String normalizeText(String text) {
        return text == null || text.isBlank() ? null : text.trim();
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