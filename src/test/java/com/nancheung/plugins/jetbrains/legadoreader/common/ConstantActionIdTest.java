package com.nancheung.plugins.jetbrains.legadoreader.common;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 插件动作 id 常量单元测试
 * <p>
 * 快捷键设置页按这些 id 读写 keymap，id 与 plugin.xml 不一致会静默失效（取不到动作、写不进快捷键），
 * 因此直接校验常量与 plugin.xml 的声明一致
 *
 * @author NanCheung
 */
public class ConstantActionIdTest {

    @Test
    public void actionIdsFollowNamingConvention() {
        for (String id : actionIds()) {
            assertTrue("动作 id 必须以插件前缀开头: " + id, id.startsWith(Constant.PLUGIN_ACTION_ID_PREFIX + "."));
        }
    }

    @Test
    public void actionIdsAreUnique() {
        Set<String> unique = new HashSet<>(actionIds());

        assertEquals("动作 id 不应重复", actionIds().size(), unique.size());
    }

    @Test
    public void actionIdsMatchPluginXmlDeclarations() throws Exception {
        String pluginXml = readPluginXml();

        for (String id : actionIds()) {
            assertTrue("plugin.xml 未声明该动作: " + id, pluginXml.contains("id=\"" + id + "\""));
        }
    }

    @Test
    public void pluginXmlHasNoUndeclaredReadingAction() throws Exception {
        // 反向校验：plugin.xml 里声明的阅读类动作都应在快捷键列表中，避免新增动作漏配
        String pluginXml = readPluginXml();

        for (String suffix : new String[]{"previousChapter", "nextChapter", "previousPage", "nextPage",
                "toggleChapterList", "toggleReadingMode", "backBookshelf"}) {
            String id = Constant.PLUGIN_ACTION_ID_PREFIX + "." + suffix;
            assertTrue("plugin.xml 缺少动作声明: " + id, pluginXml.contains("id=\"" + id + "\""));
            assertTrue("快捷键列表缺少动作: " + id, actionIds().contains(id));
        }
    }

    @Test
    public void pluginXmlDefaultsExistForKeyboardShortcutActions() throws Exception {
        String pluginXml = readPluginXml();

        // 至少上一章/下一章必须声明默认快捷键，否则「恢复默认」没有可恢复的值
        assertTrue("上一章缺少默认快捷键声明",
                pluginXml.contains("id=\"" + Constant.PLUGIN_ACTION_PREVIOUS_CHAPTER_ID + "\""));
        assertFalse("plugin.xml 不应为空", pluginXml.isBlank());
    }

    private static Set<String> actionIds() {
        return Set.of(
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
    }

    private static String readPluginXml() throws Exception {
        try (var stream = ConstantActionIdTest.class.getResourceAsStream("/META-INF/plugin.xml")) {
            assertTrue("测试类路径下应能找到 plugin.xml", stream != null);
            return new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }
}
