package com.nancheung.plugins.jetbrains.legadoreader.common;

import lombok.experimental.UtilityClass;
import org.jetbrains.annotations.Nullable;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 章节正文偏移映射
 * <p>
 * 阅读 APP 保存的 {@code durChapterPos} 基于它净化后的正文（替换规则生效、图片压缩为单字符占位），
 * 而插件正文经过替换规则与图片标记整理后长度、标记写法都不同，两种偏移不能直接混用。
 * 这里用「当前位置的正文片段」在目标文本中反查对应位置，消除长度差；
 * 片段找不到（如被替换规则改写）且长度比例悬殊时退回原偏移，避免把进度推到章尾。
 *
 * @author NanCheung
 */
@UtilityClass
public class ChapterOffsetMapper {

    /**
     * 单个文本块锚点的最大长度：足够区分重复段落，又不会轻易跨过被改写的区域
     */
    private static final int ANCHOR_LENGTH = 16;

    /**
     * 文本块锚点的最小可用长度，太短的片段容易误匹配
     */
    private static final int MIN_ANCHOR_LENGTH = 4;

    /**
     * 最多连续尝试的文本块数量，文本被替换规则改写时逐块向后找仍可匹配的片段
     */
    private static final int MAX_ANCHOR_ATTEMPTS = 8;

    /**
     * 锚点找不到时允许使用长度比例估算的安全范围
     * <p>
     * 原文含大量图片/SVG 时整理后文本会短得多，比例会严重放大偏移（把位置推到章尾）
     */
    private static final double MIN_SAFE_SCALE = 0.5;

    private static final double MAX_SAFE_SCALE = 2.0;

    /**
     * 段评数量标记，与 ImageMarkup.sanitizeForReading 生成的一致
     */
    private static final Pattern SEGMENT_COMMENT_PATTERN = Pattern.compile("\\[\\d+\\+?]");

    /**
     * 原文中图片标签的前缀，用于回溯段评标记对应的图片起点
     */
    private static final String IMG_TAG_PREFIX = "<img";

    /**
     * 图片标签整体匹配（含网络图片与内联 data URI）
     */
    private static final Pattern IMG_TAG_PATTERN = Pattern.compile("<img[^>]*>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /**
     * 把定位文本中的偏移换算为整理后正文中的偏移（恢复阅读位置用）
     *
     * @param locatorContent  与阅读 APP 对齐的定位文本
     * @param preparedContent 插件整理后正文
     * @param locatorOffset   定位文本中的字符偏移
     * @return 整理后正文中的字符偏移
     */
    public static int toPreparedOffset(@Nullable String locatorContent, @Nullable String preparedContent, int locatorOffset) {
        return mapOffset(locatorContent, preparedContent, locatorOffset, true);
    }

    /**
     * 把整理后正文中的偏移换算为定位文本中的偏移（上报进度用）
     *
     * @param locatorContent  与阅读 APP 对齐的定位文本
     * @param preparedContent 插件整理后正文
     * @param preparedOffset  整理后正文中的字符偏移
     * @return 定位文本中的字符偏移
     */
    public static int toLocatorOffset(@Nullable String locatorContent, @Nullable String preparedContent, int preparedOffset) {
        return mapOffset(preparedContent, locatorContent, preparedOffset, false);
    }

    /**
     * 把 {@code fromContent} 中的偏移换算为 {@code toContent} 中的偏移
     *
     * @param scaleFallbackAllowed 锚点找不到时是否允许按长度比例估算；
     *                             原文含大量图片/SVG 时比例会严重放大偏移，此时应禁用
     */
    private static int mapOffset(@Nullable String fromContent, @Nullable String toContent,
                                 int fromOffset, boolean scaleFallbackAllowed) {
        if (fromOffset <= 0) {
            return 0;
        }
        // 缺少任一侧文本时无法换算，保持原偏移，避免把进度写成章首
        if (fromContent == null || fromContent.isEmpty()
                || toContent == null || toContent.isEmpty()) {
            return fromOffset;
        }

        int fromLimit = Math.min(fromOffset, fromContent.length());
        if (fromContent.equals(toContent)) {
            return Math.min(fromLimit, toContent.length());
        }

        int estimated = scaleOffset(fromLimit, fromContent.length(), toContent.length());
        int anchored = findAnchorOffset(fromContent, toContent, fromLimit, estimated);
        if (anchored >= 0) {
            return anchored;
        }
        return resolveFallback(fromContent.length(), toContent.length(), fromLimit, estimated, scaleFallbackAllowed);
    }

    /**
     * 锚点找不到时的兜底位置
     * <p>
     * 原文里大量图片/SVG 会让长度比例失真（整理后几百字对原文十几万字），
     * 直接按比例会把进度推到章尾，这种情况退回整理后偏移本身更安全
     */
    private static int resolveFallback(int fromLength, int toLength, int fromLimit,
                                       int estimated, boolean scaleFallbackAllowed) {
        if (scaleFallbackAllowed) {
            return estimated;
        }

        double ratio = fromLength <= 0 ? 1.0 : (double) toLength / fromLength;
        if (ratio >= MIN_SAFE_SCALE && ratio <= MAX_SAFE_SCALE) {
            return estimated;
        }
        return Math.min(fromLimit, toLength);
    }

    /**
     * 按文本长度比例估算偏移
     */
    private static int scaleOffset(int offset, int fromLength, int toLength) {
        if (fromLength <= 0 || toLength <= 0) {
            return 0;
        }
        long scaled = (long) offset * toLength / fromLength;
        return (int) Math.max(0, Math.min(scaled, toLength));
    }

    /**
     * 用当前位置之后的连续文本块反查目标偏移
     * <p>
     * 两侧文本的图片写法不同（插件正文是 {@code [4]} 段评或完整 img 标签，定位文本是单字符占位），
     * 所以锚点只取图片标记之间的连续文本；匹配成功后按跳过的图片数量回退到目标文本中的图片位置。
     * 单个文本块被替换规则改写时继续向后尝试若干块，避免整体退化为按比例缩放。
     *
     * @return 目标文本中的偏移；所有文本块都匹配不到时返回 -1
     */
    private static int findAnchorOffset(String fromContent, String toContent, int fromLimit, int estimated) {
        int cursor = fromLimit;
        int skippedImages = 0;

        for (int attempt = 0; attempt < MAX_ANCHOR_ATTEMPTS && cursor < fromContent.length(); attempt++) {
            // 跳过空白与图片表示，累计跳过的图片数量用于命中后回退目标位置
            while (true) {
                cursor = skipWhitespace(fromContent, cursor);
                int imageEnd = imageMarkupEnd(fromContent, cursor);
                if (imageEnd == cursor) {
                    break;
                }
                skippedImages++;
                cursor = imageEnd;
            }
            if (cursor >= fromContent.length()) {
                break;
            }

            // 取一段图片标记之间的连续文本块，去掉尾部空白避免跨行差异
            int blockEnd = cursor;
            while (blockEnd < fromContent.length()
                    && blockEnd - cursor < ANCHOR_LENGTH
                    && imageMarkupEnd(fromContent, blockEnd) == blockEnd) {
                blockEnd++;
            }
            int trimmedEnd = blockEnd;
            while (trimmedEnd > cursor && Character.isWhitespace(fromContent.charAt(trimmedEnd - 1))) {
                trimmedEnd--;
            }

            if (trimmedEnd - cursor >= MIN_ANCHOR_LENGTH) {
                String anchor = fromContent.substring(cursor, trimmedEnd);
                int found = findClosest(toContent, anchor, estimated);
                if (found >= 0) {
                    return rewindImages(toContent, found, skippedImages);
                }
            }

            if (blockEnd <= cursor) {
                break;
            }
            cursor = blockEnd;
        }
        return -1;
    }

    private static int skipWhitespace(String content, int from) {
        int index = from;
        while (index < content.length() && Character.isWhitespace(content.charAt(index))) {
            index++;
        }
        return index;
    }

    /**
     * 若指定位置是图片表示（段评数量标记 / img 标签 / 定位占位符），返回其结束位置；否则原样返回
     */
    private static int imageMarkupEnd(String content, int index) {
        if (index < 0 || index >= content.length()) {
            return index;
        }
        char current = content.charAt(index);
        if (current == ImageMarkup.LOCATOR_PLACEHOLDER_CHAR) {
            return index + 1;
        }
        if (current == '[') {
            Matcher matcher = SEGMENT_COMMENT_PATTERN.matcher(content);
            matcher.region(index, content.length());
            return matcher.lookingAt() ? matcher.end() : index;
        }
        if (current == '<') {
            Matcher matcher = IMG_TAG_PATTERN.matcher(content);
            matcher.region(index, content.length());
            return matcher.lookingAt() ? matcher.end() : index;
        }
        return index;
    }

    /**
     * 锚点前被跳过了图片表示时，把偏移回退到目标文本中对应的图片位置
     */
    private static int rewindImages(String text, int anchorPosition, int skippedImages) {
        int position = anchorPosition;
        for (int i = 0; i < skippedImages; i++) {
            int imageStart = imageMarkupStartBefore(text, position);
            if (imageStart < 0) {
                break;
            }
            position = imageStart;
        }
        return position;
    }

    /**
     * 在指定位置之前寻找紧邻的图片表示起点（占位符 / img 标签 / 段评标记）
     *
     * @return 起点；紧邻位置不是图片表示时返回 -1
     */
    private static int imageMarkupStartBefore(String text, int before) {
        int end = before - 1;
        while (end >= 0 && Character.isWhitespace(text.charAt(end))) {
            end--;
        }
        if (end < 0) {
            return -1;
        }

        char current = text.charAt(end);
        if (current == ImageMarkup.LOCATOR_PLACEHOLDER_CHAR) {
            return end;
        }
        if (current == ']') {
            int start = text.lastIndexOf('[', end);
            if (start >= 0 && SEGMENT_COMMENT_PATTERN.matcher(text.substring(start, end + 1)).matches()) {
                return start;
            }
            return -1;
        }
        if (current == '>') {
            int start = text.lastIndexOf('<', end);
            if (start < 0) {
                return -1;
            }
            String tag = text.substring(start, end + 1);
            return tag.regionMatches(true, 0, IMG_TAG_PREFIX, 0, IMG_TAG_PREFIX.length())
                    && IMG_TAG_PATTERN.matcher(tag).matches() ? start : -1;
        }
        return -1;
    }

    /**
     * 在目标文本中查找锚点，重复出现时取距离估算位置最近的一处
     */
    private static int findClosest(String text, String anchor, int estimated) {
        int best = -1;
        int bestDistance = Integer.MAX_VALUE;
        int index = text.indexOf(anchor);
        while (index >= 0) {
            int distance = Math.abs(index - estimated);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = index;
            }
            index = text.indexOf(anchor, index + 1);
        }
        return best;
    }
}
