package org.csu.mybookstore.controller.admin;

import jakarta.validation.Valid;
import org.csu.mybookstore.dto.CategoryForm;
import org.csu.mybookstore.dto.CategoryNavigation;
import org.csu.mybookstore.entity.Category;
import org.csu.mybookstore.service.CategoryService;
import org.csu.mybookstore.service.ProductService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.stream.Collectors;

/**
 * 后台分类管理：列表、新增、编辑、删除。
 * 业务规则全部在 CategoryService（失败抛 IllegalArgumentException），本类只做 try-catch → flash 回跳：
 * error.html 只渲染 ${status}/${error} 不渲染 ${message}，直接抛异常用户看不到友好文案。
 * 全部写操作 PRG：POST 无论成败一律 redirect，刷新不会重复提交。
 */
@Controller
@RequestMapping("/admin/categories")
public class AdminCategoryController {

    private final CategoryService categoryService;

    private final ProductService productService;

    public AdminCategoryController(CategoryService categoryService, ProductService productService) {
        this.categoryService = categoryService;
        this.productService = productService;
    }

    /** 分类列表：树形行（一级行 + 缩进子行），装配父级名、排序、商品数、子分类数。 */
    @GetMapping
    public String list(Model model) {
        model.addAttribute("rows", buildRows());
        return "admin/category-list";
    }

    /** 新增表单：?parentId=xx 时预选父分类（列表页「新增子分类」入口）。 */
    @GetMapping("/new")
    public String newForm(@RequestParam(value = "parentId", required = false) Long parentId, Model model) {
        if (!model.containsAttribute("form")) {
            // 校验失败回跳时保留用户已填内容（flash 里的 form 优先），首次进入才初始化
            model.addAttribute("form", new CategoryForm(null, "", parentId, "", 0));
        }
        model.addAttribute("roots", categoryService.listTree());
        return "admin/category-form";
    }

    /** 提交新增：成功回列表，失败 flash 错误 + 表单回填（保留 parentId 预选）。 */
    @PostMapping
    public String create(@Valid @ModelAttribute("form") CategoryForm form, BindingResult binding,
                         RedirectAttributes ra) {
        if (binding.hasErrors()) {
            ra.addFlashAttribute("error", binding.getAllErrors().get(0).getDefaultMessage());
            ra.addFlashAttribute("form", form);
            return "redirect:/admin/categories/new" + parentQuery(form.parentId());
        }
        try {
            categoryService.create(form);
            ra.addFlashAttribute("msg", "分类已创建");
        } catch (IllegalArgumentException | DataIntegrityViolationException e) {
            ra.addFlashAttribute("error", friendlyMessage(e));
            ra.addFlashAttribute("form", form);
            return "redirect:/admin/categories/new" + parentQuery(form.parentId());
        }
        return "redirect:/admin/categories";
    }

    /** 编辑表单：code 只读；flash 里有 form 时优先展示（校验失败回跳）。 */
    @GetMapping("/{id}/edit")
    public String edit(@PathVariable("id") Long id, Model model) {
        Category category = categoryService.findById(id)
                .orElseThrow(() -> new NoSuchElementException("分类不存在"));
        if (!model.containsAttribute("form")) {
            model.addAttribute("form", new CategoryForm(category.getId(), category.getCode(),
                    category.getParentId(), category.getName(), category.getSortOrder()));
        }
        model.addAttribute("roots", categoryService.listTree());
        return "admin/category-form";
    }

    /** 提交编辑：成功回列表，失败 flash 错误 + 表单回填。 */
    @PostMapping("/{id}")
    public String update(@PathVariable("id") Long id, @Valid @ModelAttribute("form") CategoryForm form,
                         BindingResult binding, RedirectAttributes ra) {
        if (binding.hasErrors()) {
            ra.addFlashAttribute("error", binding.getAllErrors().get(0).getDefaultMessage());
            ra.addFlashAttribute("form", form);
            return "redirect:/admin/categories/" + id + "/edit";
        }
        try {
            categoryService.update(form);
            ra.addFlashAttribute("msg", "分类已保存");
        } catch (IllegalArgumentException | DataIntegrityViolationException e) {
            ra.addFlashAttribute("error", friendlyMessage(e));
            ra.addFlashAttribute("form", form);
            return "redirect:/admin/categories/" + id + "/edit";
        }
        return "redirect:/admin/categories";
    }

    /** 删除分类：业务拒绝与外键兜底都转 flash，保证不 500。 */
    @PostMapping("/{id}/delete")
    public String delete(@PathVariable("id") Long id, RedirectAttributes ra) {
        try {
            categoryService.delete(id);
            ra.addFlashAttribute("msg", "分类已删除");
        } catch (IllegalArgumentException | DataIntegrityViolationException e) {
            ra.addFlashAttribute("error", friendlyMessage(e));
        }
        return "redirect:/admin/categories";
    }

    /** 列表行组装：树形顺序（一级行 + 子行），每行带父级名/排序/商品数/子分类数。 */
    private List<CategoryRow> buildRows() {
        Map<Long, Category> byId = categoryService.listAll().stream()
                .collect(Collectors.toMap(Category::getId, category -> category, (a, b) -> a));
        Map<Long, Long> productCounts = productService.countByCategoryId();
        List<CategoryRow> rows = new ArrayList<>();
        for (CategoryNavigation root : categoryService.listTree()) {
            Category rootEntity = byId.get(root.id());
            rows.add(new CategoryRow(root.id(), root.code(), root.name(), true, null,
                    rootEntity == null ? 0 : rootEntity.getSortOrder(),
                    productCounts.getOrDefault(root.id(), 0L),
                    root.children().size()));
            for (CategoryNavigation.Item child : root.children()) {
                Category childEntity = byId.get(child.id());
                rows.add(new CategoryRow(child.id(), child.code(), child.name(), false, root.name(),
                        childEntity == null ? 0 : childEntity.getSortOrder(),
                        productCounts.getOrDefault(child.id(), 0L), 0));
            }
        }
        return rows;
    }

    /** 新增表单回跳时保留 parentId，预选不丢失。 */
    private static String parentQuery(Long parentId) {
        return parentId == null ? "" : "?parentId=" + parentId;
    }

    /** 业务异常保留原文案；并发撞唯一键与外键兜底统一转友好文案，不把底层 SQL 错误露给页面。 */
    private static String friendlyMessage(RuntimeException e) {
        if (e instanceof IllegalArgumentException) {
            return e.getMessage();
        }
        if (e instanceof DuplicateKeyException) {
            return "分类编码或同级名称重复，请检查后重试";
        }
        return "操作失败，请稍后重试";
    }

    /**
     * 分类管理列表行：top 区分一级（加粗）与二级（缩进 + 前缀符号），
     * 行数据在 Controller 一次组装完成，模板不再做任何查询。
     */
    private record CategoryRow(Long id, String code, String name, boolean top, String parentName,
                               int sortOrder, long productCount, long childCount) {
    }
}
