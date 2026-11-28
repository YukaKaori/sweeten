package com.sweeten.catalog.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class Dessert {
    private Integer id;

    @NotBlank(message = "甜品名称不能为空")
    @Size(max = 100, message = "甜品名称长度不能超过100个字符")
    private String name;

    @NotBlank(message = "分类不能为空")
    @Pattern(regexp = "^(cake|bread|drink|dessert|icecream|snack|gift)$", message = "分类值无效")
    private String category;

    @NotNull(message = "价格不能为空")
    @DecimalMin(value = "0.01", message = "价格必须大于0")
    private Double price;

    @DecimalMin(value = "0.01", message = "原价必须大于0")
    private Double originalPrice;

    private String image;

    @Size(max = 200, message = "描述长度不能超过200个字符")
    private String description;

    @Size(max = 10, message = "图标长度不能超过10个字符")
    private String icon;

    @Min(value = 0, message = "销量不能为负数")
    private Integer sales;

    @Min(value = 0, message = "库存不能为负数")
    private Integer stock;

    /**
     * 只用于修改（PUT /desserts）：编辑表单打开时看到的库存。与 stock 一起提交时，只有数据库里的库存
     * 仍等于该值才写入新库存，否则拒绝——防止表单打开期间顾客下单扣减的库存被旧值覆盖。不是数据库列，也不会出现在响应里。
     */
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Min(value = 0, message = "库存不能为负数")
    private Integer expectedStock;

    @Min(value = 0, message = "状态值无效")
    @Max(value = 1, message = "状态值无效")
    private Integer status;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
