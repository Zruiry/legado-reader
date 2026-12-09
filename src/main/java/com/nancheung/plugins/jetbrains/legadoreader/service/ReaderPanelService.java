package com.nancheung.plugins.jetbrains.legadoreader.service;

import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
import com.nancheung.plugins.jetbrains.legadoreader.presentation.toolwindow.MainReaderPanel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * 阅读面板服务（Project Service，每个 IDE 窗口独立）
 * 替代原 MainReaderPanel 的全局单例，保证多窗口各持有自己的面板与事件处理器
 * <p>
 * 面板由 ToolWindow 创建时装配，未打开 ToolWindow 的窗口取不到面板
 *
 * @author NanCheung
 */
@Service(Service.Level.PROJECT)
public final class ReaderPanelService {

    private final Project project;

    /**
     * 当前窗口的面板，仅在 ToolWindow 创建内容时赋值，null 表示尚未打开
     */
    private MainReaderPanel panel;

    public ReaderPanelService(Project project) {
        this.project = project;
    }

    /**
     * 获取指定窗口的服务实例
     */
    public static ReaderPanelService getInstance(@NotNull Project project) {
        return project.getService(ReaderPanelService.class);
    }

    /**
     * 获取当前窗口的面板
     *
     * @return 面板实例，ToolWindow 未创建或面板已释放时为 null
     */
    @Nullable
    public MainReaderPanel getPanel() {
        if (panel != null && panel.isDisposed()) {
            // ToolWindow 内容已释放，旧面板的订阅已断开，不能再复用
            panel = null;
        }
        return panel;
    }

    /**
     * 获取当前窗口的面板，不存在或已释放则创建
     * 会创建 Swing 组件，只能在 EDT 中调用
     */
    @NotNull
    public MainReaderPanel getOrCreatePanel() {
        MainReaderPanel current = getPanel();
        if (current == null) {
            current = new MainReaderPanel(project);
            panel = current;
        }
        return current;
    }
}
