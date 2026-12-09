package com.nancheung.plugins.jetbrains.legadoreader.presentation.editorline;

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorLinePainter;
import com.intellij.openapi.editor.LineExtensionInfo;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.nancheung.plugins.jetbrains.legadoreader.service.IPaginationManager;
import com.nancheung.plugins.jetbrains.legadoreader.service.PaginationManager;
import com.nancheung.plugins.jetbrains.legadoreader.storage.PluginSettingsStorage;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.awt.*;
import java.util.Collection;
import java.util.Collections;

/**
 * 编辑器行内阅读渲染器
 * 在编辑器代码行的末尾显示书籍内容
 *
 * @author erqian.zn
 */
@Slf4j
public class ReaderEditorLinePainter extends EditorLinePainter {

    @Override
    public @Nullable Collection<LineExtensionInfo> getLineExtensions(
            @NotNull Project project,
            @NotNull VirtualFile file,
            int lineNumber) {
        try {
            return buildLineExtensions(project, lineNumber);
        } catch (Exception e) {
            // 绘制器抛出的异常会被平台记为 ERROR 级并弹「IDE Fatal Errors」，这里降级为不显示
            log.warn("行内阅读渲染失败", e);
            return null;
        }
    }

    /**
     * 构建行尾展示内容
     * 取不到分页或编辑器时返回 null，表示本行不显示
     */
    @Nullable
    private Collection<LineExtensionInfo> buildLineExtensions(@NotNull Project project, int lineNumber) {
        // 判断是否启用了行内阅读
        if (!Boolean.TRUE.equals(PluginSettingsStorage.getInstance().getState().enableShowBodyInLine)) {
            return null;
        }

        // 每次都用调用方传入的 project 重新取编辑器，不缓存，避免窗口间串用已销毁的编辑器
        if (project.isDisposed()) {
            return null;
        }
        Editor editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
        if (editor == null || editor.isDisposed()) {
            return null;
        }

        // 只在当前光标所在行显示
        int currentLine = editor.getCaretModel().getLogicalPosition().line;
        if (lineNumber != currentLine) {
            return null;
        }

        // 获取当前窗口行内阅读的分页结果
        IPaginationManager paginationManager = PaginationManager.getInstance(project)
                .forMode(PaginationManager.Mode.EDITOR_LINE);
        IPaginationManager.PageData currentPageData = paginationManager.getCurrentPage();

        if (currentPageData == null) {
            // 本窗口在章节加载时可能还没有打开的编辑器，这里惰性补建，避免一直空白
            EditorLineReaderService.getInstance().ensurePagination(project);
            return null;
        }

        // 格式化显示文本
        int totalPages = paginationManager.getTotalPages();
        String displayText = currentPageData.formatForDisplay(totalPages);

        // 设置文本样式
        TextAttributes textAttributes = new TextAttributes();
        textAttributes.setForegroundColor(PluginSettingsStorage.getInstance().getState().textBodyFontColor);
        textAttributes.setFontType(Font.ITALIC);

        return Collections.singleton(new LineExtensionInfo(displayText, textAttributes));
    }
}
