package org.csu.mybookstore.controller.admin;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.validation.Valid;
import org.csu.mybookstore.dto.CategoryNavigation;
import org.csu.mybookstore.dto.ProductForm;
import org.csu.mybookstore.entity.Category;
import org.csu.mybookstore.entity.Product;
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

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 后台商品管理：列表（筛选 + 分页）、新增、编辑、上下架、改库存、删除。
 * 业务规则全部在 ProductService（失败抛 IllegalArgumentException），本类只做 try-catch → flash 回跳：
 * error.html 只渲染 ${status}/${error} 不渲染 ${message}，直接抛异常用户看不到友好文案。
 * 全部写操作 PRG：POST 无论成败一律 redirect，刷新不会重复提交；
 * 列表行内操作（上下架/改库存/删除）的 redirect 保留当前筛选条件，操作后不丢上下文。
 */
@Controller
@RequestMapping("/admin/products")
public class AdminProductController {

    private final ProductService productService;

    private final CategoryService categoryService;

    public AdminProductController(ProductService productService, CategoryService categoryService) {
        this.productService = productService;
        this.categoryService = categoryService;
    }

    /** 商品列表：keyword/categoryId/onSale 筛选 + 分页；分类名批量查一次，模板不再逐行查询。 */
    @GetMapping
    public String list(@RequestParam(value = "keyword", required = false) String keyword,
                       @RequestParam(value = "categoryId", required = false) Long categoryId,
                       @RequestParam(value = "onSale", required = false) Integer onSale,
                       @RequestParam(value = "page", defaultValue = "1") int page,
                       Model model) {
        Page<Product> result = productService.pageAdmin(keyword, categoryId, onSale, page);
        Set<Long> categoryIds = result.getRecords().stream()
                .map(Product::getCategoryId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> categoryNames = categoryService.mapByIds(categoryIds).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().getName()));
        model.addAttribute("page", result);
        model.addAttribute("categoryNames", categoryNames);
        model.addAttribute("categoryTree", categoryService.listTree());
        model.addAttribute("keyword", keyword == null ? "" : keyword);
        model.addAttribute("categoryIdFilter", categoryId);
        model.addAttribute("onSaleFilter", onSale);
        return "admin/product-list";
    }

    /** 新增表单：flash 里有 form 时优先展示（校验失败回跳），首次进入才初始化。 */
    @GetMapping("/new")
    public String newForm(Model model) {
        if (!model.containsAttribute("form")) {
            model.addAttribute("form", new ProductForm(null, "", "", "", null, null, 0, "", "", 1, 0, null));
        }
        addFormModel(model);
        return "admin/product-form";
    }

    /** 提交新增：成功回列表，失败 flash 错误 + 表单回填。 */
    @PostMapping
    public String create(@Valid @ModelAttribute("form") ProductForm form, BindingResult binding,
                         RedirectAttributes ra) {
        if (binding.hasErrors()) {
            flashBindingError(binding, form, ra);
            return "redirect:/admin/products/new";
        }
        try {
            productService.create(form);
            ra.addFlashAttribute("msg", "商品已创建");
        } catch (IllegalArgumentException | DataIntegrityViolationException e) {
            ra.addFlashAttribute("error", friendlyMessage(e));
            ra.addFlashAttribute("form", form);
            return "redirect:/admin/products/new";
        }
        return "redirect:/admin/products";
    }

    /** 编辑表单：sku 只读；带 currentIsSecondLevel 提示旧商品挂一级分类时需改选二级。 */
    @GetMapping("/{id}/edit")
    public String edit(@PathVariable("id") Long id, Model model) {
        Product product = productService.findById(id)
                .orElseThrow(() -> new NoSuchElementException("商品不存在"));
        if (!model.containsAttribute("form")) {
            model.addAttribute("form", toForm(product));
        }
        addFormModel(model);
        ProductForm form = (ProductForm) model.getAttribute("form");
        model.addAttribute("currentIsSecondLevel", currentIsSecondLevel(form));
        model.addAttribute("currentCategoryName", currentCategoryName(form));
        return "admin/product-form";
    }

    /** 提交编辑：乐观锁失败提示刷新重试；成功回列表，失败 flash 错误 + 表单回填。 */
    @PostMapping("/{id}")
    public String update(@PathVariable("id") Long id, @Valid @ModelAttribute("form") ProductForm form,
                         BindingResult binding, RedirectAttributes ra) {
        if (binding.hasErrors()) {
            flashBindingError(binding, form, ra);
            return "redirect:/admin/products/" + id + "/edit";
        }
        try {
            productService.update(form);
            ra.addFlashAttribute("msg", "商品已保存");
        } catch (IllegalArgumentException | DataIntegrityViolationException e) {
            ra.addFlashAttribute("error", friendlyMessage(e));
            ra.addFlashAttribute("form", form);
            return "redirect:/admin/products/" + id + "/edit";
        }
        return "redirect:/admin/products";
    }

    /** 上下架：目标值由行内表单隐藏字段回传（当前值的相反），redirect 保留筛选条件。 */
    @PostMapping("/{id}/on-sale")
    public String toggleOnSale(@PathVariable("id") Long id,
                               @RequestParam(value = "onSale", defaultValue = "1") int onSale,
                               @RequestParam(value = "keyword", required = false) String keyword,
                               @RequestParam(value = "categoryId", required = false) Long categoryId,
                               @RequestParam(value = "onSaleFilter", required = false) Integer onSaleFilter,
                               @RequestParam(value = "page", defaultValue = "1") int page,
                               RedirectAttributes ra) {
        try {
            productService.toggleOnSale(id, onSale == 1);
            ra.addFlashAttribute("msg", onSale == 1 ? "商品已上架" : "商品已下架");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/products" + listQuery(keyword, categoryId, onSaleFilter, page);
    }

    /** 行内改库存：stock >= 0 由 Service 校验（product_check_4），redirect 保留筛选条件。 */
    @PostMapping("/{id}/stock")
    public String updateStock(@PathVariable("id") Long id,
                              @RequestParam("stock") int stock,
                              @RequestParam(value = "keyword", required = false) String keyword,
                              @RequestParam(value = "categoryId", required = false) Long categoryId,
                              @RequestParam(value = "onSaleFilter", required = false) Integer onSaleFilter,
                              @RequestParam(value = "page", defaultValue = "1") int page,
                              RedirectAttributes ra) {
        try {
            productService.updateStock(id, stock);
            ra.addFlashAttribute("msg", "库存已更新为 " + stock);
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/products" + listQuery(keyword, categoryId, onSaleFilter, page);
    }

    /** 删除商品：有历史引用时 Service 降级为下架并返回 false，此处提示对应文案。 */
    @PostMapping("/{id}/delete")
    public String delete(@PathVariable("id") Long id,
                         @RequestParam(value = "keyword", required = false) String keyword,
                         @RequestParam(value = "categoryId", required = false) Long categoryId,
                         @RequestParam(value = "onSaleFilter", required = false) Integer onSaleFilter,
                         @RequestParam(value = "page", defaultValue = "1") int page,
                         RedirectAttributes ra) {
        try {
            if (productService.delete(id)) {
                ra.addFlashAttribute("msg", "商品已删除");
            } else {
                ra.addFlashAttribute("msg", "该商品已有订单或购物车引用，已改为下架");
            }
        } catch (IllegalArgumentException | DataIntegrityViolationException e) {
            ra.addFlashAttribute("error", friendlyMessage(e));
        }
        return "redirect:/admin/products" + listQuery(keyword, categoryId, onSaleFilter, page);
    }

    /** 新增/编辑表单共用：分类树（一级 optgroup + 二级选项）+ 二级分类总数（无二级时禁提交）。 */
    private void addFormModel(Model model) {
        List<CategoryNavigation> tree = categoryService.listTree();
        model.addAttribute("categoryTree", tree);
        model.addAttribute("secondLevelCount",
                tree.stream().mapToInt(root -> root.children().size()).sum());
    }

    /** Product → 编辑表单；version 随表单带回，Service 据此做乐观锁判断。 */
    private static ProductForm toForm(Product product) {
        return new ProductForm(product.getId(), product.getSku(), product.getName(), product.getAuthor(),
                product.getCategoryId(), product.getPrice(), product.getStock(), product.getDescription(),
                product.getCoverImage(), product.getOnSale(), product.getSortOrder(), product.getVersion());
    }

    /** 当前商品所挂分类是否二级：种子数据商品挂在一级分类上，编辑时需提示改选二级。 */
    private boolean currentIsSecondLevel(ProductForm form) {
        return form.categoryId() != null
                && categoryService.findById(form.categoryId())
                .map(c -> c.getParentId() != null).orElse(false);
    }

    /** 当前商品所挂分类名，供「挂在一级分类下」提示文案使用。 */
    private String currentCategoryName(ProductForm form) {
        return form.categoryId() == null ? null
                : categoryService.findById(form.categoryId()).map(Category::getName).orElse(null);
    }

    /** 表单校验失败：取第一条错误文案 flash，同时带回表单保留已填内容。 */
    private static void flashBindingError(BindingResult binding, ProductForm form, RedirectAttributes ra) {
        ra.addFlashAttribute("error", binding.getAllErrors().get(0).getDefaultMessage());
        ra.addFlashAttribute("form", form);
    }

    /** 列表 redirect 的查询串：按当前筛选条件回跳，null 参数不输出（Thymeleaf 查询串同样省略 null）。 */
    private static String listQuery(String keyword, Long categoryId, Integer onSale, int page) {
        StringBuilder query = new StringBuilder("?page=").append(Math.max(1, page));
        if (keyword != null && !keyword.isBlank()) {
            query.append("&keyword=").append(URLEncoder.encode(keyword.trim(), StandardCharsets.UTF_8));
        }
        if (categoryId != null) {
            query.append("&categoryId=").append(categoryId);
        }
        if (onSale != null) {
            query.append("&onSale=").append(onSale);
        }
        return query.toString();
    }

    /** 业务异常保留原文案；并发撞 SKU 唯一键与外键兜底统一转友好文案，不把底层 SQL 错误露给页面。 */
    private static String friendlyMessage(RuntimeException e) {
        if (e instanceof IllegalArgumentException) {
            return e.getMessage();
        }
        if (e instanceof DuplicateKeyException) {
            return "该 SKU 已存在，请更换后重试";
        }
        return "操作失败，请稍后重试";
    }
}
