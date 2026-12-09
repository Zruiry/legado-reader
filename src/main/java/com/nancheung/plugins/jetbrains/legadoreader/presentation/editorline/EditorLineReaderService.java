package com.nancheung.plugins.jetbrains.legadoreader.presentation.editorline;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.nancheung.plugins.jetbrains.legadoreader.event.PaginationEvent;
import com.nancheung.plugins.jetbrains.legadoreader.event.ReadingEvent;
import com.nancheung.plugins.jetbrains.legadoreader.event.SettingsChangedEvent;
import com.nancheung.plugins.jetbrains.legadoreader.common.ImageMarkup;
import com.nancheung.plugins.jetbrains.legadoreader.manager.ReadingSessionManager;
import com.nancheung.plugins.jetbrains.legadoreader.model.ReadingSession;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.common.UIEventSubscriber;
import com.nancheung.plugins.jetbrains.legadoreader.service.IPaginationManager;
import com.nancheung.plugins.jetbrains.legadoreader.service.PaginationManager;
import com.nancheung.plugins.jetbrains.legadoreader.storage.PluginSettingsStorage;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 编辑器行内阅读服务（Application Service）
 * <p>
 * 日常流程走事件订阅，不要直接调用；仅 {@link #ensurePagination} 供绘制器惰性补建分页。
 * 章节内容多窗口共享，但每个窗口是否有打开的编辑器并不一致，
 * 因此收到章节事件后按窗口各自分页；当时拿不到编辑器的窗口稍后自行补建。
 *
 * @author NanCheung
 */
@Slf4j
@Service
public final class EditorLineReaderService extends UIEventSubscriber {

    /**
     * 正在补建分页的窗口，避免重复绘制触发重复分页
     */
    private final Set<Project> initializing = ConcurrentHashMap.newKeySet();

    public static EditorLineReaderService getInstance() {
        return ApplicationManager.getApplication().getService(EditorLineReaderService.class);
    }

    /**
     * 处理阅读事件
     */
    @Override
    protected void onReadingEvent(ReadingEvent event) {
        switch (event.type()) {
            case CHAPTER_LOADED -> handleChapterLoaded(event);
            case SESSION_ENDED -> clearPagination();
            default -> {
                // 加载中与失败不改变分页状态
            }
        }
    }

    /**
     * 处理分页事件
     * 本窗口总是刷新；开启多窗口同步时，其他窗口的翻页也会带动各窗口的行内位置
     */
    @Override
    protected void onPaginationEvent(PaginationEvent event) {
        if (event.type() == PaginationEvent.PaginationEventType.PAGE_CHANGED
                && PluginSettingsStorage.windowSyncEnabled(PluginSettingsStorage.getInstance().getState())) {
            // 各窗口行内分页宽度不同，按字符偏移重新定位
            for (Project project : openProjects()) {
                pagination(project).goToOffset(event.startOffset());
            }
        }

        refreshEditors();
        log.debug("分页事件：页码 {}/{}, 来源窗口 {}",
                event.currentPage(), event.totalPages(),
                event.project() != null ? event.project().getName() : "未知");
    }

    /**
     * 惰性补建分页
     * <p>
     * 章节加载时没有打开编辑器的窗口会被跳过（没有编辑器就没有可显示的行），
     * 待该窗口稍后有了编辑器、首次绘制行内内容时在这里补建，否则该窗口会一直没有内容。
     * 只负责调度，绘制方无需等待结果。
     */
    public void ensurePagination(@NotNull Project project) {
        if (project.isDisposed() || !initializing.add(project)) {
            return;
        }

        ApplicationManager.getApplication().invokeLater(() -> {
            try {
                if (project.isDisposed()
                        || pagination(project).getCurrentPage() != null
                        || selectedEditor(project) == null) {
                    return;
                }

                String content = sessionContent();
                if (content == null || content.isEmpty()) {
                    return;
                }

                IPaginationManager pagination = pagination(project);
                IPaginationManager.PaginationContext context = createContext(project);
                if (context == null) {
                    return;
                }

                pagination.paginate(content, context);
                pagination.goToOffset(ReadingSessionManager.getInstance().getCaretOffset());

                Editor editor = selectedEditor(project);
                if (editor != null) {
                    editor.getContentComponent().repaint();
                }

                log.info("行内分页补建完成：project={}, 共 {} 页",
                        project.getName(), pagination.getTotalPages());
            } finally {
                initializing.remove(project);
            }
        });
    }

    /**
     * 处理设置变更事件
     * 字体或行高变化会改变每页容量，行内模式开关或插图开关变化会改变正文内容
     */
    @Override
    protected void onSettingsChangedEvent(SettingsChangedEvent event) {
        switch (event.type()) {
            // 插图开关会改变正文内容（段评数量随之隐藏），因此一律以会话内容为准重排
            case FONT_SETTINGS, ALL_SETTINGS -> repaginateAll(sessionContent());
            case DISPLAY_SETTINGS -> repaginateAll(inlineReadingContent(event));
        }

        refreshEditors();
        log.info("EditorLine 设置变更处理完成");
    }

    /**
     * 行内模式开启时返回当前章节内容，关闭时返回 null
     */
    private String inlineReadingContent(SettingsChangedEvent event) {
        boolean enabled = event.enableShowBodyInLine() != null
                ? event.enableShowBodyInLine()
                : Boolean.TRUE.equals(PluginSettingsStorage.getInstance().getState().enableShowBodyInLine);

        return enabled ? sessionContent() : null;
    }

    /**
     * 当前章节内容（已按最新设置整理），行内无法渲染图片故再去掉图片标记
     */
    private String sessionContent() {
        ReadingSession session = ReadingSessionManager.getInstance().getSession();
        return session != null ? ImageMarkup.strip(session.currentContent()) : null;
    }

    /**
     * 对所有打开的窗口重排
     *
     * @param content 指定内容（用于首次建立分页）；为 null 时沿用各窗口已有内容
     */
    private void repaginateAll(String content) {
        for (Project project : openProjects()) {
            repaginate(project, content);
        }
    }

    /**
     * 章节加载成功：所有窗口按自身编辑器尺寸重排并定位
     */
    private void handleChapterLoaded(ReadingEvent event) {
        String rawContent = event.content();
        if (rawContent == null || rawContent.isEmpty()) {
            return;
        }

        // 行内无法渲染图片，去掉标记后再分页，避免标记文字占满可见内容
        String content = ImageMarkup.strip(rawContent);
        int caretOffset = ImageMarkup.toStrippedOffset(rawContent, Math.max(0, event.chapterPosition()));
        boolean toLastPage = event.direction() == ReadingEvent.Direction.PREVIOUS && caretOffset == 0;

        for (Project project : openProjects()) {
            IPaginationManager pagination = pagination(project);
            IPaginationManager.PaginationContext context = createContext(project);
            if (context == null) {
                continue;
            }

            pagination.paginate(content, context);

            if (toLastPage) {
                // 上一章：定位到最后一页
                pagination.goToPage(pagination.getTotalPages() - 1);
            } else {
                pagination.goToOffset(caretOffset);
            }
        }

        refreshEditors();
        log.info("EditorLine 事件处理完成：{}", event.chapter() != null ? event.chapter().getTitle() : "未知章节");
    }

    /**
     * 按指定窗口的当前编辑器尺寸重排
     *
     * @param content 重排内容；为 null 时沿用该窗口已有内容
     */
    private void repaginate(Project project, String content) {
        IPaginationManager pagination = pagination(project);
        String source = content != null ? content : pagination.getSourceContent();
        if (source == null || source.isEmpty()) {
            return;
        }

        IPaginationManager.PaginationContext context = createContext(project);
        if (context == null) {
            return;
        }

        int offset = pagination.getCurrentStartOffset();
        pagination.paginate(source, context);
        pagination.goToOffset(offset);
    }

    private void clearPagination() {
        for (Project project : openProjects()) {
            pagination(project).clear();
        }
        refreshEditors();
    }

    /**
     * 行内阅读的分页上下文：按设置的字数切分
     * <p>
     * 行内内容追加在代码行末尾，只有一个可见行，按编辑器尺寸排版会把整章压成极少数几页，
     * 每页内容长到无法阅读，因此改用固定字数
     */
    private IPaginationManager.PaginationContext createContext(Project project) {
        // 没有打开的编辑器时不做无意义的分页
        if (selectedEditor(project) == null) {
            return null;
        }

        int charsPerPage = PluginSettingsStorage.inlineCharsPerLine(PluginSettingsStorage.getInstance().getState());
        return IPaginationManager.PaginationContext.byCharCount(charsPerPage);
    }

    private IPaginationManager pagination(Project project) {
        return PaginationManager.getInstance(project).forMode(PaginationManager.Mode.EDITOR_LINE);
    }

    private static Project[] openProjects() {
        return ProjectManager.getInstance().getOpenProjects();
    }

    private static Editor selectedEditor(Project project) {
        if (project == null || project.isDisposed()) {
            return null;
        }
        Editor editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
        return (editor == null || editor.isDisposed()) ? null : editor;
    }

    /**
     * 刷新所有窗口的编辑器，触发行内内容重绘
     */
    private void refreshEditors() {
        ApplicationManager.getApplication().invokeLater(() -> {
            for (Project project : openProjects()) {
                Editor editor = selectedEditor(project);
                if (editor != null) {
                    editor.getContentComponent().repaint();
                }
            }
        });
    }
}
