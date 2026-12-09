package com.nancheung.plugins.jetbrains.legadoreader.presentation.statusbar;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.StatusBar;
import com.intellij.openapi.wm.StatusBarWidget;
import com.intellij.openapi.wm.StatusBarWidgetFactory;
import com.nancheung.plugins.jetbrains.legadoreader.common.Constant;
import org.jetbrains.annotations.NotNull;

/**
 * 阅读状态栏组件工厂
 * 行内阅读时用户无需打开 ToolWindow 也能看到当前阅读位置
 *
 * @author NanCheung
 */
public class ReadingStatusBarWidgetFactory implements StatusBarWidgetFactory {

    @Override
    public @NotNull String getId() {
        return Constant.PLUGIN_STATUS_BAR_WIDGET_ID;
    }

    @Override
    public @NotNull String getDisplayName() {
        return "Legado Reader 阅读位置";
    }

    @Override
    public boolean isAvailable(@NotNull Project project) {
        return true;
    }

    @Override
    public @NotNull StatusBarWidget createWidget(@NotNull Project project) {
        return new ReadingStatusBarWidget(project);
    }

    @Override
    public boolean canBeEnabledOn(@NotNull StatusBar statusBar) {
        return true;
    }
}
