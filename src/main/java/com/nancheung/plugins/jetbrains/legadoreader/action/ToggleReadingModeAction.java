package com.nancheung.plugins.jetbrains.legadoreader.action;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.nancheung.plugins.jetbrains.legadoreader.command.Command;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandBus;
import com.nancheung.plugins.jetbrains.legadoreader.command.CommandType;
import org.jetbrains.annotations.NotNull;

/**
 * 切换阅读模式显示/隐藏
 * 全局开关，同时影响 ToolWindow 和 EditorLine 两种阅读模式
 */
public class ToggleReadingModeAction extends AnAction {

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        // 状态切换与刷新由处理器与事件订阅统一处理
        CommandBus.getInstance().dispatchAsync(Command.of(e.getProject(), CommandType.TOGGLE_READING_MODE));
    }

}
