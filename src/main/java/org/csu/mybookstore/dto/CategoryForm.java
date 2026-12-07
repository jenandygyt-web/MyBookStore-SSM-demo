package org.csu.mybookstore.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 后台分类表单：新增与编辑共用。
 * code 全局唯一且创建后不可改（与 product.sku 同策略），编辑时表单只读、Service 也忽略传入值。
 * parentId 为空表示一级分类，否则必须指向一个一级分类（两级结构由 Service 校验）。
 */
public record CategoryForm(
        Long id,
        @NotBlank(message = "请输入分类编码")
        @Size(max = 32, message = "分类编码最长 32 个字符")
        String code,
        Long parentId,
        @NotBlank(message = "请输入分类名称")
        @Size(max = 50, message = "分类名称最长 50 个字符")
        String name,
        @NotNull(message = "请输入排序值")
        @Min(value = 0, message = "排序值不能小于 0")
        Integer sortOrder
) {
}
