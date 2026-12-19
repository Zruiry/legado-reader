package com.nancheung.plugins.jetbrains.legadoreader.common;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 正文图片标记处理
 * <p>
 * 服务端返回的正文里图片是文本标记，兼容 HTML {@code <img>} 与 legado 的 {@code [img]...[/img]} 写法。
 * 其中内联 SVG（data URI）并非图片，而是源站承载段落评论数之类的装饰图标，
 * 按其内嵌文本行内显示即可，否则会占用大段正文（单章可达数百个、数百 KB）。
 *
 * @author NanCheung
 */
public final class ImageMarkup {

    /**
     * 图片标记：分组 1 为 HTML 图片地址，分组 2 为方括号写法中的地址
     */
    public static final Pattern PATTERN = Pattern.compile(
            "<img[^>]*?src\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>|\\[img](.*?)\\[/img]",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /**
     * 标记整体删除，不留占位字符
     */
    private static final String REPLACEMENT = "";

    /**
     * 内联 SVG 的 data URI 前缀
     */
    private static final String SVG_DATA_PREFIX = "data:image/svg+xml";

    private static final String BASE64_MARKER = ";base64,";

    /**
     * 内联 SVG 中承载可见文本的节点，通常是段评数量
     */
    private static final Pattern SVG_TEXT = Pattern.compile(
            "<text[^>]*>(.*?)</text>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /**
     * 段评数量用英文中括号括起来，与正文区分
     */
    private static final String SEGMENT_COMMENT_OPEN = "[";

    private static final String SEGMENT_COMMENT_CLOSE = "]";

    /**
     * 段评数量标记，由 {@link #sanitizeForReading} 生成
     */
    private static final Pattern SEGMENT_COMMENT_PATTERN = Pattern.compile("\\[\\d+\\+?]");

    private ImageMarkup() {
    }

    /**
     * 整理正文供阅读使用：把内联 SVG 装饰图标换成长度极短的文本
     * <p>
     * 调用点必须在分页之前，否则分页会把这些 base64 当成正文，页码与阅读位置都会失真。
     * 网络图片标记原样保留，交由渲染层决定是否插图。
     *
     * @param content            正文
     * @param keepSegmentComment 是否保留段评数量，由「显示正文插图」开关决定
     * @return 整理后的正文；入参为 null 时返回 null
     */
    public static String sanitizeForReading(String content, boolean keepSegmentComment) {
        if (content == null || content.isEmpty()) {
            return content;
        }

        Matcher matcher = PATTERN.matcher(content);
        StringBuilder builder = new StringBuilder(content.length());

        while (matcher.find()) {
            String source = sourceOf(matcher);
            String inlineText = inlineTextOf(source, keepSegmentComment);
            // null 表示是真正的图片，保留标记等待渲染
            String replacement = inlineText != null ? inlineText : matcher.group();
            matcher.appendReplacement(builder, Matcher.quoteReplacement(replacement));
        }

        matcher.appendTail(builder);
        return builder.toString();
    }

    /**
     * 取出标记中的地址，两种写法只会命中一种
     */
    private static String sourceOf(Matcher matcher) {
        String htmlSrc = matcher.group(1);
        return htmlSrc != null ? htmlSrc : matcher.group(2);
    }

    /**
     * 内联标记的显示文本
     *
     * @return null 表示保留标记（真实图片）；空串表示丢弃该标记；其余为行内文本
     */
    private static String inlineTextOf(String source, boolean keepSegmentComment) {
        if (source == null || source.isBlank()) {
            return "";
        }
        if (!source.startsWith("data:")) {
            // 网络图片交给渲染层处理
            return null;
        }
        if (!source.startsWith(SVG_DATA_PREFIX)) {
            // 其他内联数据无法经服务端取回，留着只会变成占位方框
            return "";
        }

        String segmentComment = svgVisibleText(source);
        if (!keepSegmentComment || segmentComment.isEmpty()) {
            return "";
        }
        return SEGMENT_COMMENT_OPEN + segmentComment + SEGMENT_COMMENT_CLOSE;
    }

    /**
     * 解出内联 SVG 里的可见文本
     * <p>
     * 源站的标记形如 {@code src="data:image/svg+xml;base64,xxx,{"click":...}"}，
     * 因此 base64 之后可能紧跟一段元数据，需要按逗号截断；
     * 也兼容 URL 编码/明文的 data URI 写法
     */
    private static String svgVisibleText(String dataUri) {
        String svg = decodeSvgData(dataUri);
        if (svg == null) {
            return "";
        }

        Matcher text = SVG_TEXT.matcher(svg);
        return text.find() ? text.group(1).replaceAll("\\s+", " ").trim() : "";
    }

    /**
     * 解出 data URI 中的 SVG 原文
     *
     * @return SVG 文本；无法解析时返回 null
     */
    private static String decodeSvgData(String dataUri) {
        int marker = dataUri.indexOf(BASE64_MARKER);
        if (marker >= 0) {
            String base64 = dataUri.substring(marker + BASE64_MARKER.length());
            int comma = base64.indexOf(',');
            if (comma >= 0) {
                base64 = base64.substring(0, comma);
            }
            String decoded = decodeBase64(base64);
            if (decoded != null) {
                return decoded;
            }
        }

        // 非 base64 写法：data:image/svg+xml;charset=utf-8,<svg .../>（可能经过 URL 编码）
        int comma = dataUri.indexOf(',');
        if (comma < 0) {
            return null;
        }
        String payload = dataUri.substring(comma + 1);
        try {
            return URLDecoder.decode(payload, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return payload;
        }
    }

    /**
     * 判断图片地址是否为内联 data URI（如段评 SVG 图标）
     * <p>
     * 这类地址没有可请求的远端资源，不应再交给服务端下载
     */
    public static boolean isInlineDataUri(String url) {
        return url != null && url.regionMatches(true, 0, "data:", 0, "data:".length());
    }

    private static String decodeBase64(String base64) {
        if (base64.isEmpty()) {
            return null;
        }
        try {
            return new String(Base64.getDecoder().decode(base64), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException standardFailed) {
            try {
                return new String(Base64.getUrlDecoder().decode(base64), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException urlSafeFailed) {
                return null;
            }
        }
    }

    /**
     * 去除全部图片标记
     *
     * @return 处理后的正文；入参为 null 时返回 null
     */
    public static String strip(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        return PATTERN.matcher(text).replaceAll(REPLACEMENT);
    }

    /**
     * 阅读 APP 定位文本中的图片占位字符（对象替换字符），每个图片标记占 1 个字符
     */
    public static final char LOCATOR_PLACEHOLDER_CHAR = '\uFFFC';

    /**
     * 把正文压缩成与阅读 APP 净化正文等价的「定位文本」用于进度换算
     * <p>
     * 阅读 APP 的 durChapterPos 基于它净化后的正文，图片（含内联 SVG 段评）在排版中只占 1 个字符；
     * 必须先把超长的图片标记压缩，否则原文偏移会被 base64 撑大，导致 APP 定位到章节末尾。
     *
     * @param content 正文
     * @return 图片标记替换为单字符占位后的正文；入参为 null 时返回 null
     */
    public static String toLocatorText(String content) {
        if (content == null || content.isEmpty()) {
            return content;
        }
        return PATTERN.matcher(content).replaceAll(String.valueOf(LOCATOR_PLACEHOLDER_CHAR));
    }

    /**
     * 去掉段评数量标记
     * <p>
     * 仅供显示层使用：标记已在整理时写进正文，不能在这里改动原文，
     * 否则分页偏移与阅读进度会随之漂移
     */
    public static String stripSegmentComments(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        return SEGMENT_COMMENT_PATTERN.matcher(text).replaceAll("");
    }

    /**
     * 把原始正文中的偏移换算为去除标记后的偏移
     * <p>
     * 行内阅读按去标记后的正文分页，恢复阅读位置时需要这个换算；
     * 无图片标记时结果与入参相同。
     *
     * @param rawText   原始正文
     * @param rawOffset 原始正文中的字符偏移
     * @return 去标记后正文中的字符偏移
     */
    public static int toStrippedOffset(String rawText, int rawOffset) {
        if (rawText == null || rawText.isEmpty() || rawOffset <= 0) {
            return Math.max(0, rawOffset);
        }

        int limit = Math.min(rawOffset, rawText.length());
        int removed = 0;

        Matcher matcher = PATTERN.matcher(rawText);
        while (matcher.find() && matcher.start() < limit) {
            int coveredEnd = Math.min(matcher.end(), limit);
            removed += coveredEnd - matcher.start() - REPLACEMENT.length();
        }

        return Math.max(0, limit - removed);
    }
}
