package com.nancheung.plugins.jetbrains.legadoreader.api.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 在线搜书结果
 * 字段与服务端返回保持宽容匹配，未声明字段忽略
 *
 * @author NanCheung
 */
@Data
public class SearchBookResultDTO {

    @JsonProperty("name")
    private String name;

    @JsonProperty("author")
    private String author;

    @JsonProperty("bookUrl")
    private String bookUrl;

    @JsonProperty("origin")
    private String origin;

    @JsonProperty("originName")
    private String originName;

    @JsonProperty("intro")
    private String intro;

    @JsonProperty("coverUrl")
    private String coverUrl;

    @JsonProperty("kind")
    private String kind;

    @JsonProperty("wordCount")
    private String wordCount;

    /**
     * 目录页地址，回传服务端可省去一次书源请求
     */
    @JsonProperty("tocUrl")
    private String tocUrl;

    /**
     * 书源变量，部分书源依赖它才能正确解析
     */
    @JsonProperty("variable")
    private String variable;

    @JsonProperty("type")
    private Integer type;

    @JsonProperty("latestChapterTitle")
    private String latestChapterTitle;

    @JsonProperty("totalChapterNum")
    private Integer totalChapterNum;
}
