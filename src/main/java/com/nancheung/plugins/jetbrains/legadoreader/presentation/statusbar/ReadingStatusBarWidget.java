package com.nancheung.plugins.jetbrains.legadoreader.presentation.statusbar;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.StatusBar;
import com.intellij.openapi.wm.StatusBarWidget;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.util.Consumer;
import com.intellij.util.messages.MessageBusConnection;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookDTO;
import com.nancheung.plugins.jetbrains.legadoreader.common.Constant;
import com.nancheung.plugins.jetbrains.legadoreader.event.PaginationEvent;
import com.nancheung.plugins.jetbrains.legadoreader.event.ReaderEvent;
import com.nancheung.plugins.jetbrains.legadoreader.event.ReaderEventListener;
import com.nancheung.plugins.jetbrains.legadoreader.manager.ReadingSessionManager;
import com.nancheung.plugins.jetbrains.legadoreader.model.ReadingSession;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.MainReaderPanel;
import com.nancheung.plugins.jetbrains.legadoreader.service.IPaginationManager;
import com.nancheung.plugins.jetbrains.legadoreader.service.PaginationManager;
import com.nancheung.plugins.jetbrains.legadoreader.service.ReaderPanelService;
import com.nancheung.plugins.jetbrains.legadoreader.storage.PluginSettingsStorage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.awt.*;
import java.awt.event.MouseEvent;

/**
 * 阅读位置状态栏组件
 * 显示「书名 · 第 x/y 章 · 第 a/b 页」，点击展开目录
 * <p>
 * 页码取本窗口 ToolWindow 视图的分页结果，与正文面板显示保持一致
 *
 * @author NanCheung
 */
public class ReadingStatusBarWidget implements StatusBarWidget, StatusBarWidget.TextPresentation {

    private final Project project;
    private final MessageBusConnection connection;

    private volatile StatusBar statusBar;

    public ReadingStatusBarWidget(Project project) {
        this.project = project;
        this.connection = project.getMessageBus().connect();
        this.connection.subscribe(ReaderEventListener.TOPIC, this::onEvent);
    }

    @Override
    public @NotNull String ID() {
        return Constant.PLUGIN_STATUS_BAR_WIDGET_ID;
    }

    @Override
    public @Nullable WidgetPresentation getPresentation() {
        return this;
    }

    @Override
    public void install(@NotNull StatusBar statusBar) {
        this.statusBar = statusBar;
    }

    @Override
    public void dispose() {
        connection.disconnect();
        statusBar = null;
    }

    @Override
    public @NotNull String getText() {
        ReadingSession session = ReadingSessionManager.getInstance().getSession();
        if (session == null || session.book() == null) {
            return "";
        }

        BookDTO book = session.book();
        int chapterIndex = session.currentChapterIndex();
        int totalChapters = session.chapters() != null ? session.chapters().size() : 0;

        IPaginationManager pagination = PaginationManager.getInstance(project)
                .forMode(PaginationManager.Mode.TOOL_WINDOW);
        IPaginationManager.PageData page = pagination.getCurrentPage();
        int currentPage = page != null ? page.pageIndex() + 1 : 0;

        return "%s · 第 %d/%d 章 · 第 %d/%d 页".formatted(
                book.getName(), chapterIndex + 1, totalChapters, currentPage, pagination.getTotalPages());
    }

    @Override
    public float getAlignment() {
        return Component.CENTER_ALIGNMENT;
    }

    @Override
    public @NotNull String getTooltipText() {
        return "点击展开章节目录";
    }

    @Override
    public @NotNull Consumer<MouseEvent> getClickConsumer() {
        return event -> showChapterList();
    }

    /**
     * 事件到达时刷新文本；应用级主题需要在 EDT 更新状态栏
     */
    private void onEvent(ReaderEvent event) {
        if (event instanceof PaginationEvent paginationEvent
                && !paginationEvent.belongsTo(project)
                && !PluginSettingsStorage.windowSyncEnabled(PluginSettingsStorage.getInstance().getState())) {
            // 未开启多窗口同步时，其他窗口的翻页不影响本窗口显示
            return;
        }

        ApplicationManager.getApplication().invokeLater(() -> {
            StatusBar current = statusBar;
            if (current != null) {
                current.updateWidget(ID());
            }
        });
    }

    private void showChapterList() {
        ToolWindow toolWindow = ToolWindowManager.getInstance(project).getToolWindow(Constant.PLUGIN_TOOL_WINDOW_NAME);
        if (toolWindow != null) {
            toolWindow.activate(null);
        }

        MainReaderPanel panel = ReaderPanelService.getInstance(project).getPanel();
        if (panel != null) {
            panel.showTextBodyPanel();
            panel.showChapterListPopup();
        }
    }
}
