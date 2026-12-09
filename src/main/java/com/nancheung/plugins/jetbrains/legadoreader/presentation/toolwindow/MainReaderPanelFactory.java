package com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import com.nancheung.plugins.jetbrains.legadoreader.service.ReaderPanelService;
import org.jetbrains.annotations.NotNull;

public class MainReaderPanelFactory implements ToolWindowFactory {

    @Override
    public void createToolWindowContent(@NotNull Project project, @NotNull ToolWindow toolWindow) {
        //获取内容工厂的实例
        ContentFactory contentFactory = ContentFactory.getInstance();

        // 每个窗口使用自己的面板实例，避免多窗口共用同一个 Swing 组件
        MainReaderPanel mainReaderPanel = ReaderPanelService.getInstance(project).getOrCreatePanel();

        // 初始化地址历史记录（延迟访问 Service）
        mainReaderPanel.initAddressHistory();

        // 获取用于 toolWindow显示的内容
        Content content = contentFactory.createContent(mainReaderPanel.getComponent(), "", false);
        // 面板订阅的事件连接随 Content 释放，避免窗口关闭后仍收到回调
        content.setDisposer(mainReaderPanel);
        // 给 toolWindow设置内容
        toolWindow.getContentManager().addContent(content);
    }
}
