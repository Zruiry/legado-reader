package com.nancheung.plugins.jetbrains.legadoreader.api.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 替换规则
 * 字段与阅读服务端保持一致，未声明的字段在宽容模式下忽略
 *
 * @author NanCheung
 */
@Data
public class ReplaceRuleDTO {

    @JsonProperty("name")
    private String name;

    /**
     * 匹配表达式（isRegex 为 true 时按正则处理）
     */
    @JsonProperty("pattern")
    private String pattern;

    /**
     * 替换内容
     */
    @JsonProperty("replacement")
    private String replacement;

    @JsonProperty("isRegex")
    private Boolean isRegex;

    @JsonProperty("isEnabled")
    private Boolean isEnabled;

    /**
     * 执行顺序，越小越先执行
     */
    @JsonProperty("order")
    private Integer order;
}
