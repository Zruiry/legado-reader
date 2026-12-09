package com.nancheung.plugins.jetbrains.legadoreader.command.payload;

/**
 * 跳转章节参数
 *
 * @param chapterIndex 目标章节索引
 * @param offset 章节正文内的目标偏移，0 表示章节开头
 * @author NanCheung
 */
public record JumpToChapterPayload(
        int chapterIndex,
        /**
         * 章节正文内的目标偏移，0 表示章节开头
         */
        int offset
) implements CommandPayload {

    /**
     * 仅指定章节，定位到章节开头
     */
    public JumpToChapterPayload(int chapterIndex) {
        this(chapterIndex, 0);
    }
}
