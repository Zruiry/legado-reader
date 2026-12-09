package com.nancheung.plugins.jetbrains.legadoreader.api;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 阅读服务 API 端点
 * 所有请求路径集中在此定义，避免各处硬编码
 *
 * @author NanCheung
 */
@Getter
@AllArgsConstructor
public enum AddressEnum {
    /**
     * 获取书架目录
     */
    GET_BOOKSHELF("/getBookshelf"),

    /**
     * 获取正文内容
     */
    GET_BOOK_CONTENT("/getBookContent"),

    /**
     * 获取章节目录
     */
    GET_CHAPTER_LIST("/getChapterList"),

    /**
     * 保存阅读进度
     */
    SAVE_BOOK_PROGRESS("/saveBookProgress"),

    /**
     * 获取封面图片
     */
    COVER("/cover"),

    /**
     * 获取正文插图
     */
    IMAGE("/image"),

    /**
     * 在线搜书（WebSocket 端点）
     */
    SEARCH_BOOK("/searchBook"),

    /**
     * 保存书籍（加入书架 / 更新目录）
     */
    SAVE_BOOK("/saveBook"),

    /**
     * 删除书籍
     */
    DELETE_BOOK("/deleteBook"),

    /**
     * 获取书源列表
     */
    GET_BOOK_SOURCES("/getBookSources"),

    /**
     * 保存书源
     */
    SAVE_BOOK_SOURCES("/saveBookSources"),

    /**
     * 删除书源
     */
    DELETE_BOOK_SOURCES("/deleteBookSources"),

    /**
     * 获取替换规则
     */
    GET_REPLACE_RULES("/getReplaceRules"),

    /**
     * 测试替换规则
     */
    TEST_REPLACE_RULE("/testReplaceRule"),
    ;

    private final String address;
}
