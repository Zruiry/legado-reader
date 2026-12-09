package com.nancheung.plugins.jetbrains.legadoreader.service;

import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
import com.nancheung.plugins.jetbrains.legadoreader.manager.ReadingSessionManager;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.MainReaderPanel;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.panel.TextBodyPanel;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * 分页协调器（Project Service）
 * <p>
 * 把「内容变化」「视图尺寸/字体变化」两类触发统一到分页器上：
 * 分页前记录字符偏移，分页后按偏移定位，保证 resize 或换字体时阅读位置不跳字。
 * 同时兼容组件尚未布局（宽高为 0）的情况，先挂起内容，待尺寸事件到达再分页。
 *
 * @author NanCheung
 */
@Slf4j
@Service(Service.Level.PROJECT)
public final class PaginationCoordinator {

    private final Project project;

    /**
     * 面板尚未布局时挂起的待分页内容
     */
    private volatile String pendingContent;

    private volatile int pendingCaretOffset;

    public PaginationCoordinator(Project project) {
        this.project = project;
    }

    public static PaginationCoordinator getInstance(@NotNull Project project) {
        return project.getService(PaginationCoordinator.class);
    }

    /**
     * 章节内容就绪：分页并定位到共享阅读位置
     *
     * @return 定位后的当前页；面板未布局时返回 null，内容挂起等待尺寸事件
     */
    @Nullable
    public IPaginationManager.PageData paginateContent(@Nullable String content, int caretOffset) {
        TextBodyPanel panel = textBodyPanel();
        if (panel == null || content == null || content.isEmpty()) {
            return null;
        }

        IPaginationManager.PaginationContext context = panel.createPaginationContext();
        if (context == null) {
            pendingContent = content;
            pendingCaretOffset = caretOffset;
            log.debug("面板尚未布局，挂起分页等待尺寸就绪");
            return null;
        }

        IPaginationManager manager = toolWindowPagination();
        manager.paginate(content, context);

        IPaginationManager.PageData page = manager.goToOffset(caretOffset);
        log.debug("正文分页完成：共 {} 页，定位偏移 {}", manager.getTotalPages(), caretOffset);
        return page;
    }

    /**
     * 视图尺寸或字体变化：以当前尺寸重排并保持字符位置
     *
     * @return 重排后的当前页
     */
    @Nullable
    public IPaginationManager.PageData repaginate() {
        TextBodyPanel panel = textBodyPanel();
        if (panel == null) {
            return null;
        }

        IPaginationManager manager = toolWindowPagination();
        String content = manager.getSourceContent();
        if (content == null || content.isEmpty()) {
            return null;
        }

        IPaginationManager.PaginationContext context = panel.createPaginationContext();
        if (context == null) {
            return null;
        }

        int offset = manager.getCurrentStartOffset();
        manager.paginate(content, context);
        IPaginationManager.PageData page = manager.goToOffset(offset);

        if (page != null) {
            // 重排后页码可能变化，同步回共享位置，供其他窗口按各自宽度定位
            ReadingSessionManager.getInstance().setCaretOffset(page.startOffset());
        }

        log.debug("分页重排完成：共 {} 页，保持偏移 {}", manager.getTotalPages(), offset);
        return page;
    }

    /**
     * 面板尺寸变化入口：优先补做挂起的分页，否则执行重排
     */
    public void onPanelResized() {
        String content = pendingContent;
        if (content != null) {
            pendingContent = null;
            IPaginationManager.PageData page = paginateContent(content, pendingCaretOffset);
            // 面板首次布局前加载的章节，补做分页后要把光标放到记住的阅读位置
            moveCaretTo(page);
            return;
        }

        repaginate();
    }

    /**
     * 按页起始偏移定位光标
     */
    private void moveCaretTo(@Nullable IPaginationManager.PageData page) {
        if (page == null) {
            return;
        }

        TextBodyPanel panel = textBodyPanel();
        if (panel == null) {
            return;
        }

        int textPosition = panel.toTextPosition(page.startOffset());
        panel.setCaretPosition(textPosition);
        panel.scrollToPosition(textPosition);
    }

    /**
     * 丢弃挂起状态（返回书架时调用）
     */
    public void reset() {
        pendingContent = null;
        pendingCaretOffset = 0;
        toolWindowPagination().clear();
    }

    private IPaginationManager toolWindowPagination() {
        return PaginationManager.getInstance(project).forMode(PaginationManager.Mode.TOOL_WINDOW);
    }

    @Nullable
    private TextBodyPanel textBodyPanel() {
        if (project.isDisposed()) {
            return null;
        }

        MainReaderPanel panel = ReaderPanelService.getInstance(project).getPanel();
        return panel == null ? null : panel.getTextBodyPanel();
    }
}
