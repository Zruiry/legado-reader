package com.nancheung.plugins.jetbrains.legadoreader.common;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.Assert.assertEquals;

/**
 * 章节正文偏移映射单元测试
 *
 * @author NanCheung
 */
public class ChapterOffsetMapperTest {

    /**
     * 构造源站内联 SVG 段评图标标记
     */
    private static String svgIconTag(String commentCount) {
        String svg = "<svg viewBox='0 0 100 100'><text x='10' y='50'>" + commentCount + "</text></svg>";
        String base64 = Base64.getEncoder().encodeToString(svg.getBytes(StandardCharsets.UTF_8));
        return "<img src=\"data:image/svg+xml;base64," + base64 + "\">";
    }

    @Test
    public void sameContentKeepsOffset() {
        String content = "第一章 正文内容，用来测试偏移。";

        assertEquals(5, ChapterOffsetMapper.toLocatorOffset(content, content, 5));
        assertEquals(5, ChapterOffsetMapper.toPreparedOffset(content, content, 5));
    }

    @Test
    public void nonPositiveOffsetReturnsZero() {
        assertEquals(0, ChapterOffsetMapper.toLocatorOffset("aa", "bb", 0));
        assertEquals(0, ChapterOffsetMapper.toPreparedOffset("aa", "bb", -3));
    }

    @Test
    public void missingContentKeepsOriginalOffset() {
        assertEquals(12, ChapterOffsetMapper.toLocatorOffset(null, "整理后正文", 12));
        assertEquals(12, ChapterOffsetMapper.toLocatorOffset("", "整理后正文", 12));
        assertEquals(12, ChapterOffsetMapper.toPreparedOffset("原始正文", null, 12));
    }

    @Test
    public void mapsOffsetAcrossSvgSanitize() {
        String prefix = "开头一段正文内容，";
        String icon = svgIconTag("99+");
        String suffix = "这里是第二页开始的位置，后面还有很多文字用于锚点匹配。";
        String raw = prefix + icon + suffix;
        String prepared = ImageMarkup.sanitizeForReading(raw, true);
        String locator = ImageMarkup.toLocatorText(raw);
        // 整理后的正文：开头一段正文内容，[99+]这里是第二页开始的位置...
        int preparedOffset = prepared.indexOf("这里是第二页");

        int locatorOffset = ChapterOffsetMapper.toLocatorOffset(locator, prepared, preparedOffset);

        assertEquals(locator.indexOf("这里是第二页"), locatorOffset);
        assertEquals(preparedOffset, ChapterOffsetMapper.toPreparedOffset(locator, prepared, locatorOffset));
    }

    @Test
    public void mapsCommentOffsetToLocatorPlaceholder() {
        String raw = "开头一段正文内容，" + svgIconTag("4")
                + "目标段落从段评之后开始，后面还有足够多的文字用于锚点匹配。";
        String prepared = ImageMarkup.sanitizeForReading(raw, true);
        String locator = ImageMarkup.toLocatorText(raw);
        int preparedOffset = prepared.indexOf("[4]");

        int locatorOffset = ChapterOffsetMapper.toLocatorOffset(locator, prepared, preparedOffset);

        assertEquals(locator.indexOf(ImageMarkup.LOCATOR_PLACEHOLDER_CHAR), locatorOffset);
    }

    @Test
    public void mapsOffsetWhenSentenceContainsSegmentComments() {
        String raw = "陈骁点了点头也开始思索了，现在可以确定慕容云空和影杀绝对是勾结在了一起，"
                + svgIconTag("4")
                + "不过他们将时间定为了陈骁的订婚宴，一看就是来者不善。"
                + svgIconTag("12")
                + "如果目标不是自己，那么就是陈骁以及他父亲了。";
        String prepared = ImageMarkup.sanitizeForReading(raw, true);
        String locator = ImageMarkup.toLocatorText(raw);
        int preparedOffset = prepared.indexOf("订婚宴");

        int locatorOffset = ChapterOffsetMapper.toLocatorOffset(locator, prepared, preparedOffset);

        assertEquals(locator.indexOf("订婚宴"), locatorOffset);
    }

    @Test
    public void mapsOffsetWhenPageStartsAfterSeveralComments() {
        String raw = "开头正文。" + svgIconTag("4") + svgIconTag("9")
                + "这里开始第二页的正文内容，后面有足够长的句子用于匹配。";
        String prepared = ImageMarkup.sanitizeForReading(raw, true);
        String locator = ImageMarkup.toLocatorText(raw);
        int preparedOffset = prepared.indexOf("这里开始第二页");

        int locatorOffset = ChapterOffsetMapper.toLocatorOffset(locator, prepared, preparedOffset);

        assertEquals(locator.indexOf("这里开始第二页"), locatorOffset);
    }

    @Test
    public void mapsOffsetForNetworkImageTag() {
        String raw = "第一段正文。<img src=\"https://example.com/a.jpg\">"
                + "第二段正文从这里开始，后面有足够长的文字用于锚点匹配。";
        String prepared = ImageMarkup.sanitizeForReading(raw, true);
        String locator = ImageMarkup.toLocatorText(raw);

        int afterImagePrepared = prepared.indexOf("第二段正文");
        assertEquals(locator.indexOf("第二段正文"),
                ChapterOffsetMapper.toLocatorOffset(locator, prepared, afterImagePrepared));

        int atImagePrepared = prepared.indexOf("<img");
        assertEquals(locator.indexOf(ImageMarkup.LOCATOR_PLACEHOLDER_CHAR),
                ChapterOffsetMapper.toLocatorOffset(locator, prepared, atImagePrepared));
    }

    @Test
    public void doesNotBlowUpOffsetWhenAnchorMissingInLongRaw() {
        // 原文含大量图片标记（模拟段评 SVG 撑大长度），整理后文本很短且锚点在原文中找不到
        String raw = svgIconTag("4").repeat(200) + "原始正文";
        String prepared = "被替换规则改写的正文内容，原文中找不到这段文字。" + "x".repeat(20);
        String locator = ImageMarkup.toLocatorText(raw);

        int locatorOffset = ChapterOffsetMapper.toLocatorOffset(locator, prepared, 5);

        // 不能按长度比例放大到章尾，应退回整理后偏移本身
        assertEquals(5, locatorOffset);
    }

    @Test
    public void picksClosestMatchWhenAnchorRepeats() {
        String repeated = "这里是重复出现的段落内容，用于测试锚点选择。";
        String raw = repeated + "中间有一些不同文字" + repeated;
        int secondStart = raw.indexOf(repeated, 1);

        // 即使文本被整体缩短，重复锚点也应取离估算位置最近的一处
        String shortened = raw.replace("中间有一些不同文字", "短");
        int preparedOffset = shortened.indexOf(repeated, 1);
        int locatorOffset = ChapterOffsetMapper.toLocatorOffset(raw, shortened, preparedOffset);

        assertEquals(secondStart, locatorOffset);
    }

    @Test
    public void fallsBackToScaleWhenAnchorMissing() {
        String locator = "y".repeat(400);
        String prepared = "x".repeat(200);

        int locatorOffset = ChapterOffsetMapper.toLocatorOffset(locator, prepared, 50);

        // 长度比例在安全范围内时按比例估算：50 / 200 * 400 = 100
        assertEquals(100, locatorOffset);
    }
}
