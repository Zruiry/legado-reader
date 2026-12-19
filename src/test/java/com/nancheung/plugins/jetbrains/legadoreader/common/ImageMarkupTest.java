package com.nancheung.plugins.jetbrains.legadoreader.common;

import org.junit.Test;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 正文图片标记处理单元测试
 *
 * @author NanCheung
 */
public class ImageMarkupTest {

    /**
     * 构造源站那种内联 SVG 段评图标标记
     *
     * @param withMetadata 是否在 base64 之后附带源站的 click 元数据（真实数据里两者同在 src 引号内）
     */
    private static String svgIconTag(String commentCount, boolean withMetadata) {
        String svg = "<svg viewBox='0 0 100 100'><text x='10' y='50'>" + commentCount + "</text></svg>";
        String base64 = Base64.getEncoder().encodeToString(svg.getBytes(StandardCharsets.UTF_8));
        String metadata = withMetadata ? ",{\"click\":\"showCmt('url','番茄','段评')\",\"style\":\"text\"}" : "";
        return "<img src=\"data:image/svg+xml;base64," + base64 + metadata + "\">";
    }

    @Test
    public void sanitizeReplacesSvgIconWithItsInlineText() {
        String content = "正文。%s下一段。".formatted(svgIconTag("99+", false));

        assertEquals("正文。[99+]下一段。", ImageMarkup.sanitizeForReading(content, true));
    }

    @Test
    public void sanitizeWrapsSegmentCommentInEnglishBrackets() {
        String content = "%s正文".formatted(svgIconTag("1024", false));

        assertEquals("[1024]正文", ImageMarkup.sanitizeForReading(content, true));
    }

    @Test
    public void sanitizeDropsSegmentCommentWhenDisabled() {
        // 「显示正文插图」关闭时段评数量一并隐藏
        String content = "前%s后".formatted(svgIconTag("99+", true));

        assertEquals("前后", ImageMarkup.sanitizeForReading(content, false));
    }

    @Test
    public void sanitizeHandlesUrlEncodedSvgDataUri() {
        String svg = "<svg viewBox='0 0 100 100'><text x='10' y='50'>7</text></svg>";
        String encoded = URLEncoder.encode(svg, StandardCharsets.UTF_8);
        String content = "前<img src=\"data:image/svg+xml;charset=utf-8," + encoded + "\">后";

        assertEquals("前[7]后", ImageMarkup.sanitizeForReading(content, true));
        assertEquals("前后", ImageMarkup.sanitizeForReading(content, false));
    }

    @Test
    public void detectsInlineDataUri() {
        assertTrue(ImageMarkup.isInlineDataUri("data:image/svg+xml;base64,xxx"));
        assertTrue(ImageMarkup.isInlineDataUri("DATA:image/png;base64,xxx"));
        assertFalse(ImageMarkup.isInlineDataUri("https://example.com/a.jpg"));
        assertFalse(ImageMarkup.isInlineDataUri(null));
    }

    @Test
    public void toLocatorTextCompressesEveryImageMarkupToOneChar() {
        String placeholder = String.valueOf(ImageMarkup.LOCATOR_PLACEHOLDER_CHAR);
        String content = "前"
                + svgIconTag("4", false)
                + "<img src=\"https://a.com/1.jpg\">"
                + "[img]https://a.com/2.jpg[/img]"
                + "后";

        assertEquals("前" + placeholder.repeat(3) + "后", ImageMarkup.toLocatorText(content));
        assertNull(ImageMarkup.toLocatorText(null));
        assertEquals("", ImageMarkup.toLocatorText(""));
    }

    @Test
    public void sanitizeHandlesSourceMetadataInsideSrcAttribute() {
        // 实测数据里 base64 之后紧跟 ,{"click":...}，且都在 src 的引号内
        String content = "正文。%s".formatted(svgIconTag("1024", true));

        String result = ImageMarkup.sanitizeForReading(content, true);

        assertEquals("正文。[1024]", result);
        assertTrue("不应残留元数据", !result.contains("click"));
        assertTrue("不应残留 base64", !result.contains("base64"));
    }

    @Test
    public void sanitizeDropsUnfetchableInlineData() {
        // 非 SVG 的内联图片无法经服务端取回，留着只会变成占位方框
        assertEquals("前后", ImageMarkup.sanitizeForReading(
                "前<img src=\"data:image/gif;base64,R0lGODlhAQABAAAAACw=\">后", true));
    }

    @Test
    public void sanitizeKeepsNetworkImageMarkers() {
        String html = "前<img src=\"https://a.com/1.jpg\">后";
        assertEquals(html, ImageMarkup.sanitizeForReading(html, true));

        String bracket = "前[img]https://a.com/1.jpg[/img]后";
        assertEquals(bracket, ImageMarkup.sanitizeForReading(bracket, true));
    }

    @Test
    public void sanitizeLeavesPlainTextUntouched() {
        String plain = "　　普通正文，没有标记。\n　　第二段。";
        assertEquals(plain, ImageMarkup.sanitizeForReading(plain, true));
        assertNull(ImageMarkup.sanitizeForReading(null, true));
        assertEquals("", ImageMarkup.sanitizeForReading("", true));
    }

    @Test
    public void sanitizeDropsSvgWithoutVisibleText() {
        String svg = "<svg viewBox='0 0 10 10'><path d='M0 0'/></svg>";
        String base64 = Base64.getEncoder().encodeToString(svg.getBytes(StandardCharsets.UTF_8));

        assertEquals("前后", ImageMarkup.sanitizeForReading(
                "前<img src=\"data:image/svg+xml;base64," + base64 + "\">后", true));
    }

    @Test
    public void stripsHtmlImageTag() {
        assertEquals("前后", ImageMarkup.strip("前<img src=\"https://a.com/1.jpg\">后"));
    }

    @Test
    public void stripSegmentCommentsRemovesOnlyCommentCounts() {
        // 行内阅读不显示评论数，仅在显示层去掉
        assertEquals("正文。", ImageMarkup.stripSegmentComments("正文。[99+]"));
        assertEquals("前后", ImageMarkup.stripSegmentComments("[1024]前[3+]后"));

        // 普通正文不受影响
        String plain = "　　他说：“这是第[一]次。”";
        assertEquals(plain, ImageMarkup.stripSegmentComments(plain));
        assertNull(ImageMarkup.stripSegmentComments(null));
        assertEquals("", ImageMarkup.stripSegmentComments(""));
    }

    @Test
    public void stripsBracketImageTag() {
        assertEquals("前后", ImageMarkup.strip("前[img]https://a.com/1.jpg[/img]后"));
    }

    @Test
    public void stripsMultipleTagsAndIsCaseInsensitive() {
        String text = "a<IMG SRC='1.png'>b[img]2.png[/img]c";

        assertEquals("abc", ImageMarkup.strip(text));
    }

    @Test
    public void keepsTextWithoutImageUntouched() {
        assertEquals("纯文本\n第二行", ImageMarkup.strip("纯文本\n第二行"));
        assertEquals("", ImageMarkup.strip(""));
        assertNull(ImageMarkup.strip(null));
    }

    @Test
    public void offsetConversionMatchesStrippedText() {
        String raw = "前<img src=\"1.jpg\">后";
        String stripped = ImageMarkup.strip(raw);

        // 标记整体删除，标记前的偏移不变
        assertEquals(0, ImageMarkup.toStrippedOffset(raw, 0));
        assertEquals(1, ImageMarkup.toStrippedOffset(raw, 1));

        // 标记之后的偏移按删除量回退，换算结果应指向 stripped 中同一个字
        assertEquals(stripped.length(), ImageMarkup.toStrippedOffset(raw, raw.length()));
        assertEquals(stripped.indexOf('后'), ImageMarkup.toStrippedOffset(raw, raw.indexOf('后')));
    }

    @Test
    public void offsetConversionIsIdentityWithoutImages() {
        String raw = "没有任何图片标记";

        for (int offset = 0; offset <= raw.length(); offset++) {
            assertEquals("无图片时偏移应保持不变", offset, ImageMarkup.toStrippedOffset(raw, offset));
        }
    }

    @Test
    public void offsetConversionClampsToRange() {
        String raw = "ab<img src=\"1.jpg\">cd";

        assertEquals(0, ImageMarkup.toStrippedOffset(raw, -5));
        assertEquals(ImageMarkup.strip(raw).length(),
                ImageMarkup.toStrippedOffset(raw, raw.length() + 100));

        // 无法判断正文时保持偏移不变，避免把位置算到别处
        assertEquals(3, ImageMarkup.toStrippedOffset(null, 3));
    }
}
