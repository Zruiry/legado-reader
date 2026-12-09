package com.nancheung.plugins.jetbrains.legadoreader.action;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.ApiUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookDTO;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.MainReaderPanel;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.panel.BookshelfPanel;
import com.nancheung.plugins.jetbrains.legadoreader.service.ApiCapabilityService;
import com.nancheung.plugins.jetbrains.legadoreader.service.ReaderPanelService;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.CompletableFuture;

/**
 * 从书架移除书籍
 * 属于不可逆的写操作，执行前必须二次确认
 */
@Slf4j
public class DeleteBookAction extends AnAction {

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        if (project == null) {
            return;
        }

        MainReaderPanel mainPanel = ReaderPanelService.getInstance(project).getPanel();
        if (mainPanel == null) {
            return;
        }

        BookshelfPanel bookshelfPanel = mainPanel.getBookshelfPanel();
        BookDTO book = bookshelfPanel.getSelectedBook();
        if (book == null) {
            Messages.showInfoMessage(project, "请先选择一本书。", "移除书籍");
            return;
        }

        int choice = Messages.showYesNoDialog(
                project,
                "确定从书架移除《" + book.getName() + "》吗？该操作会同步到阅读服务端。",
                "移除书籍",
                Messages.getWarningIcon()
        );

        if (choice != Messages.YES) {
            return;
        }

        CompletableFuture.runAsync(() -> {
            try {
                ApiUtil.deleteBook(book);
                log.info("已从书架移除：{}", book.getName());
                // 刷新书架以反映服务端最新状态
                ApplicationManager.getApplication().invokeLater(bookshelfPanel::refreshBookshelf);
            } catch (Exception ex) {
                log.warn("移除书籍失败：{}", book.getName(), ex);
                ApplicationManager.getApplication().invokeLater(() -> Messages.showErrorDialog(
                        project, "移除失败：" + ex.getMessage(), "移除书籍"));
            }
        }, AppExecutorUtil.getAppExecutorService());
    }

    @Override
    public void update(@NotNull AnActionEvent e) {
        // 服务端不支持写操作时直接隐藏入口，避免用户反复点击必然失败的功能
        e.getPresentation().setEnabledAndVisible(
                ApiCapabilityService.getInstance().isAvailable(ApiCapabilityService.Feature.WRITE));
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        // actionPerformed 会访问 Swing 组件，统一在 EDT 调度
        return ActionUpdateThread.EDT;
    }
}
