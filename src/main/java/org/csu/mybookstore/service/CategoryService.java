package org.csu.mybookstore.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.csu.mybookstore.dto.CategoryNavigation;
import org.csu.mybookstore.dto.CategoryView;
import org.csu.mybookstore.entity.Category;
import org.csu.mybookstore.mapper.CategoryMapper;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 商品分类服务：提供首页分类导航的只读查询，不涉及商品查询、HTTP 与页面逻辑。
 */
@Service
public class CategoryService {

    private final CategoryMapper categoryMapper;

    public CategoryService(CategoryMapper categoryMapper) {
        this.categoryMapper = categoryMapper;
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
}