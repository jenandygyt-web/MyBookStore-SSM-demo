package org.csu.mybookstore.controller;

import jakarta.servlet.http.HttpSession;
import org.csu.mybookstore.dto.BookView;
import org.csu.mybookstore.dto.CategoryView;
import org.csu.mybookstore.dto.SessionUser;
import org.csu.mybookstore.service.CartService;
import org.csu.mybookstore.service.CategoryService;
import org.csu.mybookstore.service.ProductService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/**
 * 页面控制器：负责图书列表与图书详情的视图编排。
 * 数据全部来自数据库（category / product 表，只取 on_sale = 1），
 * 过滤、排序与数量限制由 Service 决定，本类只做参数透传与视图跳转。
 * 账户相关路由由 AccountController 负责，购物车由 CartController 负责，订单由 OrderController 负责。
 */
@Controller
public class PageController {

    /** 详情页相关推荐条数 */
    private static final int RELATED_LIMIT = 4;

    private final CategoryService categoryService;

    private final ProductService productService;

    private final CartService cartService;

    public PageController(CategoryService categoryService, ProductService productService, CartService cartService) {
        this.categoryService = categoryService;
        this.productService = productService;
        this.cartService = cartService;
    }

    @ModelAttribute("year")
    public int year() {
        return java.time.Year.now().getValue();
    }

    /** 顶部购物车角标：按 loginUser 会话中的当前用户统计真实件数，未登录为 0。 */
    @ModelAttribute("cartCount")
    public int cartCount(HttpSession session) {
        SessionUser su = (SessionUser) session.getAttribute(SessionUser.SESSION_KEY);
        return cartService.count(su == null ? null : su.id());
    }

    /** 首页（登录后回跳地址）：统一交给 /main，复用 ProductController 装配的首页数据。 */
    @GetMapping({"/home", "/Main.html"})
    public String home() {
        return "redirect:/main";
    }

    /** 图书列表：支持分类、关键词、价格区间与排序，全部下推到 SQL。 */
    @GetMapping({"/category", "/Category.html"})
    public String category(
            @RequestParam(value = "c", required = false) String c,
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "p", required = false) String p,
            @RequestParam(value = "sort", defaultValue = "default") String sort,
            Model model) {

        List<BookView> books = productService.search(c, q, p, sort);
        Map<String, Long> counts = productService.countByCategoryCode();
        CategoryView activeCategory = categoryService.findByCode(c)
                .map(CategoryView::of)
                .orElse(null);

        model.addAttribute("categoryCounts", counts);
        model.addAttribute("categories", categoryService.listTopCategories());
        model.addAttribute("books", books);
        model.addAttribute("total", books.size());
        model.addAttribute("activeCategory", activeCategory);
        model.addAttribute("activeCode", c == null ? "all" : c);
        model.addAttribute("keyword", q == null ? "" : q);
        model.addAttribute("price", p == null ? "" : p);
        model.addAttribute("sort", sort);
        return "category";
    }

    /** 图书详情：按 sku 查上架商品，查不到按 404 处理。 */
    @GetMapping({"/product/{sku}", "/Product.html"})
    public String product(@PathVariable(value = "sku", required = false) String sku, Model model) {
        if (sku == null || sku.isBlank()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "缺少图书编号");
        }
        BookView book = productService.findBySku(sku)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "没有找到这本书：" + sku));
        model.addAttribute("book", book);
        model.addAttribute("related", productService.related(book, RELATED_LIMIT));
        return "product";
    }
}