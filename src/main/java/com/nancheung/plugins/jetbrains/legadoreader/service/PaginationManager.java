package com.nancheung.plugins.jetbrains.legadoreader.service;

import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
import com.nancheung.plugins.jetbrains.legadoreader.storage.PluginSettingsStorage;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 分页管理器（Project Service，每个 IDE 窗口独立）
 * <p>
 * 分页结果依赖窗口宽度，无法跨窗口共享，因此由 Application 级降为 Project 级。
 * 同一窗口内 ToolWindow 面板与编辑器行内阅读尺寸不同，各自持有独立分页会话，互不覆盖。
 *
 * @author NanCheung
 */
@Slf4j
@Service(Service.Level.PROJECT)
public final class PaginationManager {

    /**
     * 分页会话类型：同一窗口内不同阅读视图各用一份
     */
    public enum Mode {
        /**
         * ToolWindow 正文面板
         */
        TOOL_WINDOW,

        /**
         * 编辑器行内阅读
         */
        EDITOR_LINE
    }

    private final Map<Mode, IPaginationManager> sessions = new ConcurrentHashMap<>();

    public static PaginationManager getInstance(@NotNull Project project) {
        return project.getService(PaginationManager.class);
    }

    /**
     * 当前生效的阅读视图
     * 行内模式开启时，快捷键翻页作用在编辑器行内分页结果上
     */
    @NotNull
    public static Mode activeMode() {
        return Boolean.TRUE.equals(PluginSettingsStorage.getInstance().getState().enableShowBodyInLine)
                ? Mode.EDITOR_LINE
                : Mode.TOOL_WINDOW;
    }

    /**
     * 获取指定视图的分页会话
     */
    public IPaginationManager forMode(@NotNull Mode mode) {
        return sessions.computeIfAbsent(mode, key -> new Session());
    }

    /**
     * 清空所有视图的分页数据
     */
    public void clearAll() {
        sessions.values().forEach(IPaginationManager::clear);
    }

    /**
     * 单个分页会话
     * 线程安全：页列表与当前页用 AtomicReference 管理，内容与上下文为 volatile
     */
    private static final class Session implements IPaginationManager {

        private final AtomicReference<PageData> currentPage = new AtomicReference<>();
        private final AtomicReference<List<PageData>> pages = new AtomicReference<>(List.of());

        private volatile String sourceContent;
        private volatile PaginationContext context;

        @Override
        public void paginate(String content, PaginationContext context) {
            this.sourceContent = content;
            this.context = context;

            if (content == null || content.isEmpty()) {
                pages.set(List.of());
                currentPage.set(null);
                log.debug("分页完成：内容为空");
                return;
            }

            List<TextLayoutEngine.PageRange> ranges = context.isCharCountBased()
                    ? TextLayoutEngine.layoutByCharCount(content, context.charsPerPage())
                    : TextLayoutEngine.layout(
                    content,
                    context.metrics(),
                    context.maxWidth(),
                    context.maxHeight(),
                    context.lineHeight()
            );

            List<PageData> newPages = new ArrayList<>(ranges.size());
            for (TextLayoutEngine.PageRange range : ranges) {
                newPages.add(new PageData(
                        range.pageIndex(),
                        range.startOffset(),
                        range.endOffset(),
                        content.substring(range.startOffset(), range.endOffset())
                ));
            }

            List<PageData> immutablePages = List.copyOf(newPages);
            pages.set(immutablePages);

            // 新内容默认定位到第一页
            currentPage.set(immutablePages.isEmpty() ? null : immutablePages.get(0));

            log.debug("分页完成，共 {} 页", immutablePages.size());
        }

        @Override
        @Nullable
        public PageData repaginate() {
            String content = sourceContent;
            PaginationContext currentContext = context;

            if (content == null || content.isEmpty() || currentContext == null) {
                return currentPage.get();
            }

            int offset = getCurrentStartOffset();
            paginate(content, currentContext);
            return goToOffset(offset);
        }

        @Override
        @Nullable
        public PageData getCurrentPage() {
            return currentPage.get();
        }

        @Override
        public int getCurrentStartOffset() {
            PageData current = currentPage.get();
            return current == null ? 0 : current.startOffset();
        }

        @Override
        @Nullable
        public String getSourceContent() {
            return sourceContent;
        }

        @Override
        @Nullable
        public PageData nextPage() {
            PageData current = currentPage.get();
            List<PageData> pageList = pages.get();

            if (current == null || pageList.isEmpty()) {
                return null;
            }

            int nextIndex = current.pageIndex() + 1;
            if (nextIndex >= pageList.size()) {
                return null;
            }

            PageData next = pageList.get(nextIndex);
            currentPage.set(next);
            return next;
        }

        @Override
        @Nullable
        public PageData previousPage() {
            PageData current = currentPage.get();
            List<PageData> pageList = pages.get();

            if (current == null || pageList.isEmpty()) {
                return null;
            }

            int prevIndex = current.pageIndex() - 1;
            if (prevIndex < 0) {
                return null;
            }

            PageData prev = pageList.get(prevIndex);
            currentPage.set(prev);
            return prev;
        }

        @Override
        @Nullable
        public PageData goToPage(int pageIndex) {
            List<PageData> pageList = pages.get();

            if (pageList.isEmpty() || pageIndex < 0 || pageIndex >= pageList.size()) {
                log.debug("无效的页码索引: {}", pageIndex);
                return null;
            }

            PageData target = pageList.get(pageIndex);
            currentPage.set(target);
            return target;
        }

        @Override
        @Nullable
        public PageData goToOffset(int offset) {
            List<PageData> pageList = pages.get();
            if (pageList.isEmpty()) {
                return null;
            }

            PageData target = findPageByOffset(pageList, offset);
            currentPage.set(target);
            return target;
        }

        @Override
        public int getTotalPages() {
            return pages.get().size();
        }

        @Override
        public void clear() {
            pages.set(List.of());
            currentPage.set(null);
            sourceContent = null;
            context = null;
        }

        /**
         * 找到包含指定偏移的页；偏移越界时取首页或末页
         */
        private static PageData findPageByOffset(List<PageData> pageList, int offset) {
            for (PageData page : pageList) {
                if (offset < page.endOffset()) {
                    return page;
                }
            }
            return pageList.getLast();
        }
    }
}
