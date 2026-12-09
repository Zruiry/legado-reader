package com.nancheung.plugins.jetbrains.legadoreader.event;

import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * 分页事件
 * UI 层根据此事件更新当前页显示
 *
 * @param eventId     事件唯一 ID
 * @param timestamp   事件时间戳
 * @param commandId   关联的指令 ID
 * @param project     发起翻页的窗口；窗口只响应属于自己的分页事件
 * @param type        分页事件类型
 * @param currentPage 当前页码（从 1 开始）
 * @param totalPages  总页数
 * @param startOffset 当前页在章节内容中的起始偏移
 * @param pageContent 当前页内容（可选）
 * @author NanCheung
 */
public record PaginationEvent(
        String eventId,
        long timestamp,
        @Nullable String commandId,
        @Nullable Project project,
        PaginationEventType type,
        int currentPage,
        int totalPages,
        int startOffset,
        @Nullable String pageContent
) implements ReaderEvent {

    /**
     * 分页事件类型
     */
    public enum PaginationEventType {
        /**
         * 分页完成（章节内容已分页）
         */
        PAGINATED,

        /**
         * 页码变更（翻页）
         */
        PAGE_CHANGED
    }

    /**
     * 创建"分页完成"事件
     */
    public static PaginationEvent paginated(@Nullable Project project, @Nullable String commandId,
                                            int totalPages, int currentPage, int startOffset, String content) {
        return new PaginationEvent(
                UUID.randomUUID().toString(),
                System.currentTimeMillis(),
                commandId,
                project,
                PaginationEventType.PAGINATED,
                currentPage,
                totalPages,
                startOffset,
                content
        );
    }

    /**
     * 创建"页码变更"事件
     */
    public static PaginationEvent pageChanged(@Nullable Project project, int currentPage,
                                              int totalPages, int startOffset, String content) {
        return new PaginationEvent(
                UUID.randomUUID().toString(),
                System.currentTimeMillis(),
                null,
                project,
                PaginationEventType.PAGE_CHANGED,
                currentPage,
                totalPages,
                startOffset,
                content
        );
    }

    /**
     * 事件是否属于指定窗口
     * project 为 null 的事件视为全局事件，所有窗口都响应
     */
    public boolean belongsTo(@Nullable Project target) {
        return project == null || project.equals(target);
    }
}
