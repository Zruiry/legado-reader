package com.nancheung.plugins.jetbrains.legadoreader.storage;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.ui.JBColor;
import com.intellij.util.xmlb.annotations.OptionTag;
import com.nancheung.plugins.jetbrains.legadoreader.storage.converter.FontConverter;
import com.nancheung.plugins.jetbrains.legadoreader.storage.converter.JBColorConverter;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 插件设置存储服务（Application Service）
 * 使用 IntelliJ Platform 的 PersistentStateComponent 进行持久化
 *
 * @author NanCheung
 */
@Service
@State(name = "LegadoReaderSettings", storages = @Storage("nancheung-legadoReader-settings.xml"))
public final class PluginSettingsStorage implements PersistentStateComponent<PluginSettingsStorage.State> {

    /**
     * 自定义 API 参数数据类
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CustomParam {
        public String name = "";
        public String value = "";

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            CustomParam that = (CustomParam) o;
            return Objects.equals(name, that.name) && Objects.equals(value, that.value);
        }

        @Override
        public int hashCode() {
            return Objects.hash(name, value);
        }
    }

    /**
     * 内部状态类，用于 XML 序列化
     * PersistentStateComponent 框架会自动检测字段变化并持久化
     */
    public static class State {
        /**
         * 正文字体颜色
         */
        @OptionTag(converter = JBColorConverter.class)
        public JBColor textBodyFontColor = JBColor.green;

        /**
         * 正文字体（包含字体名称、样式、大小）
         */
        @OptionTag(converter = FontConverter.class)
        public Font textBodyFont = EditorColorsManager
                .getInstance()
                .getGlobalScheme()
                .getFont(EditorFontType.PLAIN);

        /**
         * 正文字体行高倍数
         */
        public Double textBodyLineHeight = 1.5;

        /**
         * 正文背景色（null 表示跟随主题默认背景）
         */
        @OptionTag(converter = JBColorConverter.class)
        public JBColor textBodyBackgroundColor = null;

        /**
         * 段落间距（像素）
         */
        public Integer textBodyParagraphSpacing = 0;

        /**
         * 首行缩进（像素）
         */
        public Integer textBodyFirstLineIndent = 0;

        /**
         * 正文对齐方式，取值见 {@link TextAlignment#name()}
         */
        public String textBodyAlignment = TextAlignment.LEFT.name();

        /**
         * 是否隐藏章节标题（仅显示正文）
         */
        public Boolean hideChapterTitle = false;

        /**
         * 是否在正文中显示插图
         */
        public Boolean enableBodyImage = true;

        /**
         * API 自定义参数列表
         */
        public List<CustomParam> apiCustomParams = new ArrayList<>(List.of(
                new CustomParam("source", "legado-reader"),
                new CustomParam("accessToken", "nanchueng")
        ));

        /**
         * 是否启用错误日志
         */
        public Boolean enableErrorLog = false;

        /**
         * 是否启用行内模式
         */
        public Boolean enableShowBodyInLine = false;

        /**
         * 行内阅读每页字数
         */
        public Integer inlineCharsPerLine = DEFAULT_INLINE_CHARS_PER_LINE;

        /**
         * 是否启用服务端替换规则净化正文
         */
        public Boolean enableReplaceRule = false;

        /**
         * 是否启用多窗口阅读进度同步
         * 开启后翻页与阅读位置在多个 IDE 窗口间共享，新打开的阅读窗口直接回到当前章节
         */
        public Boolean enableWindowSync = false;

        /**
         * 阅读进度定位校准（字符）
         * <p>
         * 上报给阅读服务的 durChapterPos 会加上该值：正值让 APP 打开时原阅读段落更靠上，
         * 负值更靠下，0 表示不校准
         */
        public Integer progressSyncOffset = DEFAULT_PROGRESS_SYNC_OFFSET;

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            State state = (State) o;
            return Objects.equals(textBodyFontColor, state.textBodyFontColor) &&
                    Objects.equals(textBodyFont, state.textBodyFont) &&
                    Objects.equals(textBodyLineHeight, state.textBodyLineHeight) &&
                    Objects.equals(textBodyBackgroundColor, state.textBodyBackgroundColor) &&
                    Objects.equals(textBodyParagraphSpacing, state.textBodyParagraphSpacing) &&
                    Objects.equals(textBodyFirstLineIndent, state.textBodyFirstLineIndent) &&
                    Objects.equals(textBodyAlignment, state.textBodyAlignment) &&
                    Objects.equals(hideChapterTitle, state.hideChapterTitle) &&
                    Objects.equals(enableBodyImage, state.enableBodyImage) &&
                    Objects.equals(apiCustomParams, state.apiCustomParams) &&
                    Objects.equals(enableErrorLog, state.enableErrorLog) &&
                    Objects.equals(enableShowBodyInLine, state.enableShowBodyInLine) &&
                    Objects.equals(inlineCharsPerLine, state.inlineCharsPerLine) &&
                    Objects.equals(enableReplaceRule, state.enableReplaceRule) &&
                    Objects.equals(enableWindowSync, state.enableWindowSync) &&
                    Objects.equals(progressSyncOffset, state.progressSyncOffset);
        }

        @Override
        public int hashCode() {
            return Objects.hash(textBodyFontColor, textBodyFont, textBodyLineHeight,
                    textBodyBackgroundColor, textBodyParagraphSpacing, textBodyFirstLineIndent,
                    textBodyAlignment, hideChapterTitle, enableBodyImage,
                    apiCustomParams, enableErrorLog, enableShowBodyInLine, inlineCharsPerLine,
                    enableReplaceRule, enableWindowSync, progressSyncOffset);
        }
    }

    private State state = new State();

    /**
     * 正文对齐方式
     * 用枚举保证取值收敛，持久化时只存 name
     */
    public enum TextAlignment {
        LEFT,
        CENTER,
        RIGHT,
        JUSTIFIED;

        /**
         * 按名称解析，非法值回退为左对齐
         */
        public static TextAlignment parse(String name) {
            if (name == null) {
                return LEFT;
            }
            try {
                return valueOf(name);
            } catch (IllegalArgumentException e) {
                return LEFT;
            }
        }
    }

    /**
     * 升序排列的对齐方式名称，供设置页下拉框使用
     */
    public static final List<String> TEXT_ALIGNMENT_OPTIONS = List.of(
            TextAlignment.LEFT.name(),
            TextAlignment.CENTER.name(),
            TextAlignment.RIGHT.name(),
            TextAlignment.JUSTIFIED.name()
    );

    /**
     * 行内阅读每页默认字数
     */
    public static final int DEFAULT_INLINE_CHARS_PER_LINE = 30;

    /**
     * 行内阅读每页字数的可设置范围
     */
    public static final int MIN_INLINE_CHARS_PER_LINE = 5;

    public static final int MAX_INLINE_CHARS_PER_LINE = 200;

    /**
     * 取出合法的行内每页字数，未设置或越界时回退默认值
     */
    public static int inlineCharsPerLine(@Nullable State state) {
        Integer configured = state == null ? null : state.inlineCharsPerLine;
        if (configured == null
                || configured < MIN_INLINE_CHARS_PER_LINE
                || configured > MAX_INLINE_CHARS_PER_LINE) {
            return DEFAULT_INLINE_CHARS_PER_LINE;
        }
        return configured;
    }

    /**
     * 进度定位校准的默认值（字符）
     */
    public static final int DEFAULT_PROGRESS_SYNC_OFFSET = 0;

    /**
     * 进度定位校准的可设置范围（字符），覆盖常见一整页的字数
     */
    public static final int MIN_PROGRESS_SYNC_OFFSET = -5000;

    public static final int MAX_PROGRESS_SYNC_OFFSET = 5000;

    /**
     * 进度定位校准的调节步长（字符）
     */
    public static final int PROGRESS_SYNC_OFFSET_STEP = 10;

    /**
     * 取出合法的进度定位校准值，未设置或越界时回退默认值
     */
    public static int progressSyncOffset(@Nullable State state) {
        Integer configured = state == null ? null : state.progressSyncOffset;
        if (configured == null
                || configured < MIN_PROGRESS_SYNC_OFFSET
                || configured > MAX_PROGRESS_SYNC_OFFSET) {
            return DEFAULT_PROGRESS_SYNC_OFFSET;
        }
        return configured;

    }

    /**
     * 是否显示正文插图，未设置时默认显示
     * <p>
     * 段评数量等内联装饰同属「插图」范畴，一并跟随该开关
     */
    public static boolean showBodyImage(@Nullable State state) {
        return state == null || state.enableBodyImage == null || state.enableBodyImage;
    }

    /**
     * 是否启用多窗口阅读进度同步，未设置时默认关闭
     */
    public static boolean windowSyncEnabled(@Nullable State state) {
        return state != null && Boolean.TRUE.equals(state.enableWindowSync);
    }

    /**
     * 获取服务实例
     *
     * @return 服务实例
     */
    public static PluginSettingsStorage getInstance() {
        return ApplicationManager.getApplication().getService(PluginSettingsStorage.class);
    }

    @Nullable
    @Override
    public State getState() {
        return state;
    }

    @Override
    public void loadState(@NotNull State state) {
        this.state = state;
    }

    /**
     * 切换阅读模式显示/隐藏
     * 全局开关，同时影响 ToolWindow 和 EditorLine 两种阅读模式
     *
     * @return 切换后的状态（true=启用，false=禁用）
     */
    public boolean toggleReadingMode() {
        State currentState = getState();
        boolean newState = !Boolean.TRUE.equals(currentState.enableShowBodyInLine);

        // 直接修改 State 字段，框架会自动持久化
        currentState.enableShowBodyInLine = newState;

        return newState;
    }
}
