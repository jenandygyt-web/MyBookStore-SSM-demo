package org.csu.mybookstore.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.csu.mybookstore.dto.CategoryForm;
import org.csu.mybookstore.dto.CategoryNavigation;
import org.csu.mybookstore.dto.CategoryView;
import org.csu.mybookstore.entity.Category;
import org.csu.mybookstore.entity.Product;
import org.csu.mybookstore.mapper.CategoryMapper;
import org.csu.mybookstore.mapper.ProductMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 商品分类服务：提供首页分类导航的只读查询，以及后台管理端的分类增删改。
 * 后台业务规则（两级结构、同级不重名、code 只读、删除前置校验）全部在本层校验，
 * 失败抛 IllegalArgumentException（Controller 转 flash 提示）。
 */
@Service
public class CategoryService {

    private final CategoryMapper categoryMapper;

    /** 删除分类前统计其下商品数，与商品模块解耦（直接依赖 Mapper，避免 Service 循环依赖） */
    private final ProductMapper productMapper;

    public CategoryService(CategoryMapper categoryMapper, ProductMapper productMapper) {
        this.categoryMapper = categoryMapper;
        this.productMapper = productMapper;
    }

    /**
     * 查询首页分类导航。
     * 一次 selectList 读取全部分类，SQL 按 sort_order、id 升序，父子两级共用同一份结果；
     * 随后在内存中把二级分类挂到对应的一级分类下，不为每个一级分类单独查一次子分类。
     * 一级分类没有二级分类时 children 为空列表，数据访问异常继续向上抛出。
     */
    public List<CategoryNavigation> findNavigation() {
        LambdaQueryWrapper<Category> wrapper = new LambdaQueryWrapper<>();
        wrapper.select(Category::getId, Category::getCode, Category::getParentId, Category::getName)
                .orderByAsc(Category::getSortOrder)
                .orderByAsc(Category::getId);
        List<Category> categories = categoryMapper.selectList(wrapper);

        // 排序已在 SQL 中完成，groupingBy 的收集列表保持遍历顺序，因此组内二级分类同样是 sort_order、id 升序
        Map<Long, List<Category>> childrenByParentId = categories.stream()
                .filter(category -> category.getParentId() != null)
                .collect(Collectors.groupingBy(Category::getParentId));

        return categories.stream()
                .filter(category -> category.getParentId() == null)
                .map(category -> new CategoryNavigation(
                        category.getId(),
                        category.getCode(),
                        category.getName(),
                        childrenByParentId.getOrDefault(category.getId(), List.of()).stream()
                                .map(CategoryService::toNavigationItem)
                                .toList()))
                .toList();
    }

    private static CategoryNavigation.Item toNavigationItem(Category category) {
        return new CategoryNavigation.Item(category.getId(), category.getCode(), category.getName());
    }

    /**
     * 首页分类导航条：取一级分类（parent_id 为空）转成展示视图。
     * 排序沿用 sort_order、id 升序，与分类导航保持同一口径。
     */
    public List<CategoryView> listTopCategories() {
        LambdaQueryWrapper<Category> wrapper = new LambdaQueryWrapper<>();
        wrapper.isNull(Category::getParentId)
                .orderByAsc(Category::getSortOrder)
                .orderByAsc(Category::getId);
        return categoryMapper.selectList(wrapper).stream().map(CategoryView::of).toList();
    }

    /**
     * 分类 id -> 分类，供商品装配 categoryCode / categoryName 时批量取用，避免逐条查库。
     */
    public Map<Long, Category> mapByIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        LambdaQueryWrapper<Category> wrapper = new LambdaQueryWrapper<>();
        wrapper.in(Category::getId, ids);
        return categoryMapper.selectList(wrapper).stream()
                .collect(Collectors.toMap(Category::getId, category -> category, (a, b) -> a));
    }

    /** 按 code 查一级分类，找不到返回空；供分类页判定当前分类。 */
    public Optional<Category> findByCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        LambdaQueryWrapper<Category> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Category::getCode, code);
        return categoryMapper.selectList(wrapper).stream().findFirst();
    }

    /**
     * 后台用的分类树：与 findNavigation 共用同一套组装逻辑，
     * 避免「一次 selectList + 内存组装」的写法出现两份；
     * 后台表单的上级下拉只取根（一级分类），children 供列表页遍历子行。
     */
    public List<CategoryNavigation> listTree() {
        return findNavigation();
    }

    /**
     * 后台分类列表全量数据（sort_order、id 升序）：
     * CategoryNavigation 只含展示字段，排序值等需在管理列表展示，因此额外提供实体列表供 Controller 组装行。
     */
    public List<Category> listAll() {
        return categoryMapper.selectList(new LambdaQueryWrapper<Category>()
                .orderByAsc(Category::getSortOrder)
                .orderByAsc(Category::getId));
    }

    /** 按 id 查分类，供后台编辑表单与删除前校验使用。 */
    public Optional<Category> findById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(categoryMapper.selectById(id));
    }

    /**
     * 新增分类：结构校验 + code 唯一 + 同级重名后插入。
     * 手写 INSERT 显式写 parent_key，DB 唯一索引 (parent_key, name) 作为第二道防线；
     * 并发窗口下撞唯一键抛出的 DuplicateKeyException 由 Controller 兜底转 flash。
     */
    public Long create(CategoryForm form) {
        validateStructure(form.parentId());
        ensureCodeUnique(form.code().trim(), null);
        ensureNameUnique(null, form.parentId(), form.name().trim());
        Category category = new Category();
        category.setCode(form.code().trim());
        category.setParentId(form.parentId());
        category.setName(form.name().trim());
        category.setSortOrder(form.sortOrder());
        categoryMapper.insertWithParentKey(category);
        return category.getId();
    }

    /**
     * 编辑分类：code 创建后不可改，直接忽略表单传入的 code（SQL 也不更新该列）；
     * parent_key 随 parent_id 同步改写，唯一索引依然生效。
     */
    public void update(CategoryForm form) {
        if (form.id() == null || categoryMapper.selectById(form.id()) == null) {
            throw new IllegalArgumentException("分类不存在");
        }
        // 自引用防护：外键只做 RESTRICT 不拦自引用，不拦会把一级分类改成自己的子分类
        if (form.parentId() != null && form.parentId().equals(form.id())) {
            throw new IllegalArgumentException("分类不能挂在自身下面");
        }
        validateStructure(form.parentId());
        ensureNameUnique(form.id(), form.parentId(), form.name().trim());
        Category category = new Category();
        category.setId(form.id());
        category.setParentId(form.parentId());
        category.setName(form.name().trim());
        category.setSortOrder(form.sortOrder());
        category.setUpdatedAt(LocalDateTime.now());
        categoryMapper.updateWithParentKey(category);
    }

    /**
     * 删除分类：有二级分类或有商品时拒绝（category 被 category.parent_id 与
     * product.category_id 外键 ON DELETE RESTRICT 引用，先按业务语义给出友好提示；
     * 并发窗口下新插入引用导致的外键冲突由 Controller catch DataIntegrityViolationException 兜底）。
     */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        Category category = findById(id).orElseThrow(() -> new IllegalArgumentException("分类不存在"));
        if (category.getParentId() == null) {
            long children = categoryMapper.selectCount(
                    new LambdaQueryWrapper<Category>().eq(Category::getParentId, id));
            if (children > 0) {
                throw new IllegalArgumentException("该分类下还有 " + children + " 个二级分类，请先处理子分类");
            }
        }
        long products = productMapper.selectCount(
                new LambdaQueryWrapper<Product>().eq(Product::getCategoryId, id));
        if (products > 0) {
            throw new IllegalArgumentException("该分类下还有 " + products + " 个商品，无法删除");
        }
        categoryMapper.deleteById(id);
    }

    /** 两级结构：二级分类的父必须存在且本身是一级分类（不允许三级）。 */
    private void validateStructure(Long parentId) {
        if (parentId == null) {
            return;
        }
        Category parent = categoryMapper.selectById(parentId);
        if (parent == null) {
            throw new IllegalArgumentException("上级分类不存在");
        }
        if (parent.getParentId() != null) {
            throw new IllegalArgumentException("只支持两级分类，不能在二级分类下再建子分类");
        }
    }

    /** code 全局唯一（DB 有 UNIQUE KEY (code)；这里先查一次给出友好文案，撞键由 Controller 兜底）。 */
    private void ensureCodeUnique(String code, Long excludeId) {
        LambdaQueryWrapper<Category> wrapper = new LambdaQueryWrapper<Category>().eq(Category::getCode, code);
        if (excludeId != null) {
            wrapper.ne(Category::getId, excludeId);
        }
        if (categoryMapper.selectCount(wrapper) > 0) {
            throw new IllegalArgumentException("该分类编码已存在");
        }
    }

    /**
     * 同级重名校验（第一道防线）。
     * 为什么 DB 唯一索引 (parent_key, name) 不够：种子数据里 6 个一级分类的 parent_key 全是 NULL，
     * MySQL 唯一索引对 NULL 不去重，一级分类重名在 DB 层拦不住，必须在这里按 parent_id 语义拦截；
     * 新增数据的 parent_key 由手写 INSERT 写成 0/父 id，DB 层同时生效，两道防线都保留。
     */
    private void ensureNameUnique(Long excludeId, Long parentId, String name) {
        LambdaQueryWrapper<Category> wrapper = new LambdaQueryWrapper<Category>().eq(Category::getName, name);
        if (parentId == null) {
            wrapper.isNull(Category::getParentId);
        } else {
            wrapper.eq(Category::getParentId, parentId);
        }
        if (excludeId != null) {
            wrapper.ne(Category::getId, excludeId);
        }
        if (categoryMapper.selectCount(wrapper) > 0) {
            throw new IllegalArgumentException(
                    parentId == null ? "同级分类下已存在同名分类" : "该父分类下已存在同名分类");
        }
    }
}