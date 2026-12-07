package org.csu.mybookstore.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * 后台商品表单：新增与编辑共用。
 * sku 全局唯一且创建后不可改（与 category.code 同策略），编辑时表单只读、Service 也忽略传入值；
 * categoryId 必须指向二级分类（由 Service 校验）；
 * version 是编辑时的隐藏字段，用于乐观锁，Service 据此判断是否已被其它操作修改。
 */
public record ProductForm(
        Long id,
        @NotBlank(message = "请输入 SKU")
        @Pattern(regexp = "^[A-Za-z0-9-]{3,40}$", message = "SKU 需为 3-40 位字母、数字或连字符")
        String sku,
        @NotBlank(message = "请输入书名")
        @Size(max = 100, message = "书名最长 100 个字符")
        String name,
        @NotBlank(message = "请输入作者")
        @Size(max = 50, message = "作者最长 50 个字符")
        String author,
        @NotNull(message = "请选择分类")
        Long categoryId,
        @NotNull(message = "请输入价格")
        @DecimalMin(value = "0.01", message = "价格必须大于 0")
        BigDecimal price,
        @NotNull(message = "请输入库存")
        @Min(value = 0, message = "库存不能小于 0")
        Integer stock,
        @Size(max = 5000, message = "简介最长 5000 个字符")
        String description,
        @Size(max = 255, message = "封面路径最长 255 个字符")
        String coverImage,
        Integer onSale,
        @Min(value = 0, message = "排序值不能小于 0")
        Integer sortOrder,
        Long version
) {
}
