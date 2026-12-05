package org.csu.mybookstore.dto;

import org.csu.mybookstore.entity.Category;

/**
 * 展示用分类视图：category 表只有 code/name，
 * 模板还要 mark（封面单字）、en（装饰英文）与 desc（分类页副标题），
 * 这三项都按 code 或名称确定性派生，不回写数据库。
 */
public record CategoryView(
        Long id,
        String code,
        String name,
        String en,
        String mark,
        String desc
) {

    /** code -> 英文装饰标题；未收录的 code 回退为大写 code */
    private static String englishOf(String code) {
        if (code == null) {
            return "";
        }
        return switch (code) {
            case "lit" -> "LITERATURE";
            case "tech" -> "TECHNOLOGY";
            case "hist" -> "HISTORY";
            case "biz" -> "BUSINESS";
            case "kids" -> "CHILDREN";
            case "art" -> "ART & LIFE";
            default -> code.toUpperCase();
        };
    }

    /** code -> 分类页副标题；未收录的 code 用通用文案 */
    private static String descOf(String code) {
        if (code == null) {
            return "从文学到科学，从纸页到生活。这里是我们认真挑过的书。";
        }
        return switch (code) {
            case "lit" -> "在别人的故事里，照见自己。";
            case "tech" -> "写给每一个想读懂系统的人。";
            case "hist" -> "过去并未过去，它只是换了名字。";
            case "biz" -> "把复杂世界，换算成可行动的选择。";
            case "kids" -> "把好奇心，交给会发光的纸页。";
            case "art" -> "生活之上，还有一点无用之美。";
            default -> "从文学到科学，从纸页到生活。这里是我们认真挑过的书。";
        };
    }

    /** 封面单字：取分类名首个 code point，避免把 emoji 等代理对截半 */
    private static String markOf(String name) {
        if (name == null || name.isBlank()) {
            return "书";
        }
        return new String(Character.toChars(name.trim().codePointAt(0)));
    }

    public static CategoryView of(Category category) {
        return new CategoryView(
                category.getId(),
                category.getCode(),
                category.getName(),
                englishOf(category.getCode()),
                markOf(category.getName()),
                descOf(category.getCode()));
    }
}