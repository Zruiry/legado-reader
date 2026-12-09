package com.nancheung.plugins.jetbrains.legadoreader.service;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.KeyboardShortcut;
import com.intellij.openapi.actionSystem.Shortcut;
import com.intellij.openapi.keymap.Keymap;
import com.intellij.openapi.keymap.KeymapManager;
import com.intellij.openapi.keymap.KeymapUtil;
import com.nancheung.plugins.jetbrains.legadoreader.common.Constant;
import lombok.experimental.UtilityClass;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 插件快捷键读写
 * <p>
 * 快捷键以 IDE 的 keymap 为唯一数据源，不额外持久化：
 * 读当前值即读活跃方案的生效值（含继承自父方案的默认值），
 * 恢复默认即把父方案的声明值重新写回。插件在 plugin.xml 里以 {@code keymap="$default"} 声明默认快捷键，
 * 该声明落在所有方案的父级上，因此无需在代码里重复维护一份默认值。
 *
 * @author NanCheung
 */
@UtilityClass
public class ShortcutService {

    /**
     * 参与快捷键设置的动作，按使用场景排序
     */
    private static final List<String> ACTION_IDS = List.of(
            Constant.PLUGIN_ACTION_PREVIOUS_CHAPTER_ID,
            Constant.PLUGIN_ACTION_NEXT_CHAPTER_ID,
            Constant.PLUGIN_ACTION_PREVIOUS_PAGE_ID,
            Constant.PLUGIN_ACTION_NEXT_PAGE_ID,
            Constant.PLUGIN_ACTION_TOGGLE_CHAPTER_LIST_ID,
            Constant.PLUGIN_ACTION_TOGGLE_READING_MODE_ID,
            Constant.PLUGIN_ACTION_BACK_BOOKSHELF_ID,
            Constant.PLUGIN_ACTION_SHOW_BOOK_INFO_ID,
            Constant.PLUGIN_ACTION_REFRESH_BOOKSHELF_ID,
            Constant.PLUGIN_ACTION_TOGGLE_BOOKSHELF_VIEW_ID,
            Constant.PLUGIN_ACTION_OPEN_SEARCH_BOOK_ID,
            Constant.PLUGIN_ACTION_DELETE_BOOK_ID
    );

    /**
     * 无快捷键时的显示文本
     */
    private static final String NONE_TEXT = "未设置";

    public static List<String> actionIds() {
        return ACTION_IDS;
    }

    /**
     * 动作显示名，取 plugin.xml 中声明的文本
     */
    public static String displayName(@NotNull String actionId) {
        AnAction action = ActionManager.getInstance().getAction(actionId);
        String text = action == null ? null : action.getTemplatePresentation().getText();
        return text == null || text.isBlank() ? actionId : text;
    }

    /**
     * 当前活跃的快捷键方案
     */
    public static Keymap activeKeymap() {
        return KeymapManager.getInstance().getActiveKeymap();
    }

    /**
     * 动作当前生效的快捷键
     */
    public static Shortcut[] current(@NotNull String actionId) {
        Shortcut[] shortcuts = activeKeymap().getShortcuts(actionId);
        return shortcuts == null ? Shortcut.EMPTY_ARRAY : shortcuts;
    }

    /**
     * 动作的默认快捷键（插件在父方案中的声明值）
     */
    public static Shortcut[] defaults(@NotNull String actionId) {
        Keymap parent = activeKeymap().getParent();
        if (parent == null) {
            return Shortcut.EMPTY_ARRAY;
        }
        Shortcut[] shortcuts = parent.getShortcuts(actionId);
        return shortcuts == null ? Shortcut.EMPTY_ARRAY : shortcuts;
    }

    /**
     * 格式化快捷键用于展示
     */
    public static String describe(@Nullable Shortcut[] shortcuts) {
        if (shortcuts == null || shortcuts.length == 0) {
            return NONE_TEXT;
        }
        String text = KeymapUtil.getShortcutsText(shortcuts);
        return text == null || text.isBlank() ? NONE_TEXT : text;
    }

    /**
     * 覆盖式设置快捷键：先清空该动作现有快捷键（含继承值），再写入新的
     */
    public static void replace(@NotNull String actionId, @NotNull Shortcut[] shortcuts) {
        Keymap keymap = activeKeymap();
        keymap.removeAllActionShortcuts(actionId);

        for (Shortcut shortcut : shortcuts) {
            keymap.addShortcut(actionId, shortcut);
        }
    }

    /**
     * 查找与指定快捷键冲突的其他动作
     *
     * @return 冲突动作的显示名；无冲突时为空列表
     */
    public static List<String> conflictNames(@NotNull String actionId, @NotNull KeyboardShortcut shortcut) {
        Map<String, List<KeyboardShortcut>> conflicts = activeKeymap().getConflicts(actionId, shortcut);
        if (conflicts == null || conflicts.isEmpty()) {
            return List.of();
        }

        List<String> names = new ArrayList<>(conflicts.size());
        for (String otherId : conflicts.keySet()) {
            if (!actionId.equals(otherId)) {
                names.add(displayName(otherId));
            }
        }
        return names;
    }
}
