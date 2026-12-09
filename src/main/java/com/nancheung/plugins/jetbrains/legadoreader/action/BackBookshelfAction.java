package com.nancheung.plugins.jetbrains.legadoreader.action;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.Project;
import com.nancheung.plugins.jetbrains.legadoreader.command.Command;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandBus;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandType;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.MainReaderPanel;
import com.nancheung.plugins.jetbrains.legadoreader.service.ReaderPanelService;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;

/**
 * 返回书架
 * 会话结束由指令统一处理，面板只做数据刷新，卡片切换交给 SESSION_ENDED 事件
 */
@Slf4j
public class BackBookshelfAction extends AnAction {

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        // 结束阅读会话与 UI 无关，任何上下文都要分发
        CommandBus.getInstance().dispatchAsync(Command.of(e.getProject(), CommandType.BACK_TO_BOOKSHELF));

        Project project = e.getProject();
        if (project == null) {
            log.debug("无 project 上下文，仅分发返回书架指令");
            return;
        }

        MainReaderPanel mainPanel = ReaderPanelService.getInstance(project).getPanel();
        if (mainPanel == null) {
            log.debug("窗口未创建阅读面板，仅分发返回书架指令: project={}", project.getName());
            return;
        }

        mainPanel.getBookshelfPanel().refreshBookshelf();
    }
}
