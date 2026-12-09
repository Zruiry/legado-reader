package com.nancheung.plugins.jetbrains.legadoreader.presentation.common;

import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.ActionPopupMenu;
import lombok.experimental.UtilityClass;

import javax.swing.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * 右键菜单安装工具
 * 用 ActionPopupMenu 手动触发，避免依赖平台对组件类型的特定重载
 *
 * @author NanCheung
 */
@UtilityClass
public class ContextMenuInstaller {

    /**
     * 为组件安装右键菜单
     *
     * @param component 目标组件
     * @param groupId   plugin.xml 中定义的 ActionGroup id
     */
    public static void install(JComponent component, String groupId) {
        ActionManager actionManager = ActionManager.getInstance();
        ActionPopupMenu popupMenu = actionManager.createActionPopupMenu(
                ActionPlaces.POPUP, (ActionGroup) actionManager.getAction(groupId));

        component.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                showIfPopupTrigger(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                showIfPopupTrigger(e);
            }

            private void showIfPopupTrigger(MouseEvent e) {
                // 跨平台：按下或释放都可能是触发点
                if (e.isPopupTrigger()) {
                    popupMenu.getComponent().show(e.getComponent(), e.getX(), e.getY());
                }
            }
        });
    }
}
