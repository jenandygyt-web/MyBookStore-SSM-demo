package org.csu.mybookstore.dto;

import org.csu.mybookstore.entity.Product;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * 展示用图书视图：把数据库 product 行适配成书店模板需要的字段。
 *
 * product 表只存 sku/category_id/name/author/price/stock/description/cover_image，
 * 而 category.html、product.html 还会读取 categoryName、tone、rating、publisher 等展示字段。
 * 这些字段无法从 product 表读出，也不适合为此改表结构，
 * 因此统一在 BookView 里按「确定性规则」派生：
 * 同一本书在任何页面、任何一次请求都得到相同的值，不会刷新一次变一次。
 * 派生值只用于展示，不回写数据库。
 */
public record BookView(
        Long id,
        String sku,
        String title,
        String author,
        String categoryCode,
        String categoryName,
        BigDecimal price,
        Integer stock,
        String coverImage,
        /** 列表卡片与推荐区的短摘要 */
        String summary,
        /** 详情页正文，直接来自 product.description */
        String intro,
        /** 出版社占位：product 表无此列 */
        String publisher,
        /** 评分占位：由 sku 稳定派生，范围 8.6 ~ 9.6 */
        double rating,
        /** 封面色调：由 sku 稳定散列，对应 bookstore.css 的 cover--xxx */
        String tone,
        /** ISBN 占位：product 表无此列 */
        String isbn,
        /** 页数占位：product 表无此列 */
        int pages,
        /** 出版年月占位：product 表无此列 */
        String pubDate,
        /** 角标文案：按库存/价格派生的一个展示标签 */
        String tag,
        /** 销量占位：product 表无此列，由 sku 稳定派生 */
        int sales,
        /** 作者简介占位：product 表无此列 */
        String authorBio,
        /** 目录：product 表无此列，恒为空列表，模板用 th:if 判空跳过 */
        List<String> toc
) {

    /** 封面色调取值，与 static/css/bookstore.css 中的 cover--* 类名对应 */
    private static final String[] TONES = {"rust", "forest", "navy", "plum", "sand", "teal"};

    /** 出版社占位文案：product 表无出版社列 */
    private static final String PUBLISHER_PLACEHOLDER = "本站严选";

    /** 作者简介占位文案：product 表无作者简介列 */
    private static final String AUTHOR_BIO_PLACEHOLDER = "作者简介待补充。";

    /** 摘要最大长度，超出截断并加省略号 */
    private static final int SUMMARY_LIMIT = 42;

    /**
     * 由商品与其分类信息组装展示视图。
     * categoryCode / categoryName 由调用方查分类后传入，避免在循环里查库。
     * 两个参数都可能为 null（分类被删或未挂分类），此时模板会走空值兜底分支。
     */
    public static BookView of(Product product, String categoryCode, String categoryName) {
        String sku = product.getSku();
        String description = product.getDescription();
        return new BookView(
                product.getId(),
                sku,
                product.getName(),
                product.getAuthor(),
                categoryCode,
                categoryName,
                product.getPrice(),
                product.getStock(),
                product.getCoverImage(),
                summarize(product.getName(), description),
                description,
                PUBLISHER_PLACEHOLDER,
                ratingOf(sku),
                toneOf(sku),
                isbnOf(sku),
                pagesOf(sku),
                pubDateOf(sku),
                tagOf(product),
                salesOf(sku),
                AUTHOR_BIO_PLACEHOLDER,
                List.of());
    }

    /** 摘要：优先用简介首句；简介为空时退回一句通用文案 */
    private static String summarize(String name, String description) {
        if (description == null || description.isBlank()) {
            return "《" + name + "》正版现货，满 99 包邮。";
        }
        String text = description.trim();
        int stop = text.indexOf("。");
        if (stop > 0 && stop < SUMMARY_LIMIT) {
            return text.substring(0, stop + 1);
        }
        return text.length() <= SUMMARY_LIMIT ? text : text.substring(0, SUMMARY_LIMIT) + "…";
    }

    /** 稳定散列：同一 sku 永远得到同一个非负整数 */
    private static int hash(String sku) {
        return Math.abs(Objects.hashCode(sku));
    }

    /**
     * 评分占位：product 表没有评分列，用 sku 做稳定散列映射到 8.6 ~ 9.6。
     * 同一本书在任何页面、任何次请求都得到同一分数，不会每次刷新跳动。
     */
    private static double ratingOf(String sku) {
        int value = 86 + (hash(sku) % 11); // 86 ~ 96
        return value / 10.0;
    }

    /** 封面色调占位：同样按 sku 稳定散列，保证同一本书封面配色固定 */
    private static String toneOf(String sku) {
        return TONES[hash(sku) % TONES.length];
    }

    /** ISBN 占位：按 sku 稳定生成一个 978 开头的 13 位展示号 */
    private static String isbnOf(String sku) {
        long body = Math.abs((long) sku.hashCode()) % 10_000_000_000L;
        return String.format("978-%010d", body);
    }

    /** 页数占位：按 sku 稳定映射到 180 ~ 599 页 */
    private static int pagesOf(String sku) {
        return 180 + (hash(sku) % 420);
    }

    /** 出版年月占位：按 sku 稳定映射到 2015-01 ~ 2024-12 */
    private static String pubDateOf(String sku) {
        int year = 2015 + (hash(sku) % 10);
        int month = 1 + ((hash(sku) / 10) % 12);
        return String.format("%d-%02d", year, month);
    }

    /**
     * 角标文案：优先反映真实库存状态（缺货/仅剩 N 本），
     * 库存充足时给出一个中性的“正版现货”，不伪造“畅销/经典”等营销标签。
     */
    private static String tagOf(Product product) {
        Integer stock = product.getStock();
        if (stock == null || stock <= 0) {
            return "暂时缺货";
        }
        if (stock < 50) {
            return "仅剩 " + stock + " 本";
        }
        return "正版现货";
    }

    /** 销量占位：按 sku 稳定派生，仅用于展示“人已购买” */
    private static int salesOf(String sku) {
        return 120 + (hash(sku) % 3880);
    }

    /**
     * 是否已有真实封面图：cover_image 为空、或仍指向占位图 logo.png 时返回 false，
     * 模板据此回退到 CSS 书脊，避免列表里出现一排相同的占位图。
     */
    public boolean hasCover() {
        return coverImage != null
                && !coverImage.isBlank()
                && !coverImage.contains("logo.png");
    }

    /**
     * 是否展示划线价：product 表无原价列，恒为 false，
     * 模板据此隐藏折扣与划线价区块，避免显示假的原价。
     */
    public boolean discounted() {
        return false;
    }

    /** 折扣百分比：无原价，恒为 100（即不打折） */
    public int discountPercent() {
        return 100;
    }

    /** 原价：product 表无此列，恒为 null */
    public BigDecimal originalPrice() {
        return null;
    }
}