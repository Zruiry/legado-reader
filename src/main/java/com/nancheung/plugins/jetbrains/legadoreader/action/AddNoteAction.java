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
 * 基于选中文本添加笔记
 * 选中内容会作为笔记初值，便于只补充自己的想法
 */
public class AddNoteAction extends AnAction {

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

        String selected = mainPanel.getTextBodyPanel().getSelectedText();

        String note = Messages.showInputDialog(
                project,
                "笔记内容：",
                "添加笔记",
                Messages.getInformationIcon(),
                selected,
                null
        );

        if (note == null || note.isBlank()) {
            return;
        }

        BookmarkListPanel bookmarkPanel = mainPanel.getBookmarkListPanel();
        if (!bookmarkPanel.addBookmarkAtCurrentPosition(note)) {
            Messages.showInfoMessage(project, "请先进入阅读状态再添加笔记。", "添加笔记");
            return;
        }

        mainPanel.showBookmarkListPopup();
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }
}
