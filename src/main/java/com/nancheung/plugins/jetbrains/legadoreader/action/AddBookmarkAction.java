package com.nancheung.plugins.jetbrains.legadoreader.action;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.MainReaderPanel;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.panel.BookmarkListPanel;
import com.nancheung.plugins.jetbrains.legadoreader.service.ReaderPanelService;
import org.jetbrains.annotations.NotNull;

/**
 * 在当前阅读位置添加书签
 */
public class AddBookmarkAction extends AnAction {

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

        BookmarkListPanel bookmarkPanel = mainPanel.getBookmarkListPanel();
        if (!bookmarkPanel.addBookmarkAtCurrentPosition("")) {
            Messages.showInfoMessage(project, "请先进入阅读状态再添加书签。", "添加书签");
            return;
        }

        mainPanel.showBookmarkListPopup();
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }
}
