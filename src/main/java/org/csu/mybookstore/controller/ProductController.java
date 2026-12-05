package org.csu.mybookstore.controller;

import org.csu.mybookstore.dto.BookView;
import org.csu.mybookstore.service.CategoryService;
import org.csu.mybookstore.service.ProductService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.List;

/**
 * 页面控制器：负责欢迎页与书店首页的视图编排与数据装载。
 * 数据全部来自数据库：分类读 category 表，图书读 product 表（只取 on_sale = 1），
 * 查询规则（过滤、排序、数量限制）由 Service 决定，Controller 不写业务规则。
 */
@Controller
public class ProductController {

    /** 首页新书上架条数 */
    private static final int HOME_NEW_LIMIT = 4;

    /** 首页推荐位条数 */
    private static final int HOME_PICK_LIMIT = 3;

    /** 首页本周热销条数 */
    private static final int HOME_RANKING_LIMIT = 5;

    private final CategoryService categoryService;

    private final ProductService productService;

    public ProductController(CategoryService categoryService, ProductService productService) {
        this.categoryService = categoryService;
        this.productService = productService;
    }

    /** 欢迎页：品牌介绍 + 登录入口，右侧书封堆叠取推荐位。 */
    @GetMapping({"/", "/index"})
    public String index(Model model) {
        model.addAttribute("picks", productService.listBySortOrder(HOME_PICK_LIMIT));
        return "index";
    }

    /** 首页：装载分类导航、编辑推荐、新书上架与本周热销后交给模板渲染。 */
    @GetMapping("/main")
    public String main(Model model) {
        List<BookView> picks = productService.listBySortOrder(HOME_PICK_LIMIT);
        model.addAttribute("categories", categoryService.listTopCategories());
        model.addAttribute("picks", picks);
        // 主推取推荐位第一本，模板里多处引用 ${featured}；库为空时为 null，模板已做空值兜底
        model.addAttribute("featured", picks.isEmpty() ? null : picks.get(0));
        model.addAttribute("newBooks", productService.listNewBooks(HOME_NEW_LIMIT));
        model.addAttribute("ranking", productService.listBySortOrder(HOME_RANKING_LIMIT));
        return "main";
    }
}