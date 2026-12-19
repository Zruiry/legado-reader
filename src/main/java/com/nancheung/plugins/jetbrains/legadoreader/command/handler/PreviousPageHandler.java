package com.nancheung.plugins.jetbrains.legadoreader.command.handler;

import com.intellij.openapi.project.Project;
import com.nancheung.plugins.jetbrains.legadoreader.command.Command;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandBus;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandType;
import com.nancheung.plugins.jetbrains.legadoreader.command.payload.CommandPayload;
import com.nancheung.plugins.jetbrains.legadoreader.event.EventPublisher;
import com.nancheung.plugins.jetbrains.legadoreader.event.PaginationEvent;
import com.nancheung.plugins.jetbrains.legadoreader.manager.ReadingSessionManager;
import com.nancheung.plugins.jetbrains.legadoreader.service.IPaginationManager;
import com.nancheung.plugins.jetbrains.legadoreader.service.PaginationManager;
import com.nancheung.plugins.jetbrains.legadoreader.service.ReadingProgressSyncService;
import lombok.extern.slf4j.Slf4j;

/**
 * 上一页指令处理器
 * 处理页内翻页，到达第一页时自动触发上一章
 *
 * @author NanCheung
 */
@Slf4j
public class PreviousPageHandler implements CommandHandler<CommandPayload> {

    @Override
    public CommandType supportedType() {
        return CommandType.PREVIOUS_PAGE;
    }

    @Override
    public void handle(Command command) {
        Project project = command.project();
        if (project == null || project.isDisposed()) {
            log.warn("翻页指令缺少窗口上下文，忽略");
            return;
        }

        IPaginationManager paginationManager = PaginationManager.getInstance(project)
                .forMode(PaginationManager.activeMode());
        EventPublisher publisher = EventPublisher.getInstance();

        IPaginationManager.PageData currentPage = paginationManager.getCurrentPage();

        if (currentPage == null) {
            log.warn("当前没有分页数据");
            return;
        }

        int totalPages = paginationManager.getTotalPages();
        int currentPageIndex = currentPage.pageIndex();

        if (currentPageIndex > 0) {
            // 页内翻页
            IPaginationManager.PageData prevPage = paginationManager.previousPage();

            if (prevPage != null) {
                // 更新共享阅读位置并防抖同步到阅读服务，行内模式与后台面板共用同一位置
                ReadingSessionManager.getInstance().setCaretOffset(prevPage.startOffset());
                ReadingProgressSyncService.getInstance().scheduleSync();
                publisher.publish(PaginationEvent.pageChanged(
                        project,
                        prevPage.pageIndex() + 1,
                        totalPages,
                        prevPage.startOffset(),
                        prevPage.content()
                ));
                log.debug("翻到上一页: {}/{}", prevPage.pageIndex() + 1, totalPages);
            }

        } else {
            // 第一页，触发上一章
            log.debug("已经是第一页，切换到上一章");
            CommandBus.getInstance().dispatch(Command.of(project, CommandType.PREVIOUS_CHAPTER));
        }
    }
}
