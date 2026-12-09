package com.nancheung.plugins.jetbrains.legadoreader.storage;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 书签与笔记存储（Application Service）
 * <p>
 * 定位用「书籍地址 + 章节索引 + 章节内字符偏移」，与分页结果无关，
 * 因此窗口宽度变化后书签位置依然准确
 *
 * @author NanCheung
 */
@Service
@State(name = "LegadoReaderBookmarks", storages = @Storage("nancheung-legadoReader-bookmarks.xml"))
public final class BookmarkStorage implements PersistentStateComponent<BookmarkStorage.State> {

    /**
     * 书签 / 笔记
     */
    public static class Bookmark {
        public String bookUrl = "";
        public String bookName = "";
        public int chapterIndex;
        public String chapterTitle = "";
        /**
         * 章节正文内的字符偏移
         */
        public int offset;
        /**
         * 笔记内容，空表示纯位置书签
         */
        public String note = "";
        public long createdAt;

        /**
         * 是否带笔记
         */
        public boolean hasNote() {
            return note != null && !note.isBlank();
        }
    }

    public static class State {
        public List<Bookmark> bookmarks = new ArrayList<>();
    }

    private State state = new State();

    public static BookmarkStorage getInstance() {
        return ApplicationManager.getApplication().getService(BookmarkStorage.class);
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
     * 某本书的全部书签，按章节与偏移升序
     */
    public synchronized List<Bookmark> getBookmarks(@Nullable String bookUrl) {
        if (bookUrl == null) {
            return List.of();
        }

        return state.bookmarks.stream()
                .filter(bookmark -> bookUrl.equals(bookmark.bookUrl))
                .sorted(Comparator.comparingInt((Bookmark bookmark) -> bookmark.chapterIndex)
                        .thenComparingInt(bookmark -> bookmark.offset))
                .collect(Collectors.toList());
    }

    /**
     * 添加书签，同一位置重复添加时覆盖旧记录
     */
    public synchronized void add(@NotNull Bookmark bookmark) {
        removeAt(bookmark.bookUrl, bookmark.chapterIndex, bookmark.offset);
        bookmark.createdAt = System.currentTimeMillis();
        state.bookmarks.add(bookmark);
    }

    /**
     * 移除书签
     */
    public synchronized void remove(@NotNull Bookmark bookmark) {
        state.bookmarks.removeIf(candidate -> samePosition(candidate, bookmark));
    }

    /**
     * 清空全部书签
     */
    public synchronized void clear() {
        state.bookmarks.clear();
    }

    private void removeAt(String bookUrl, int chapterIndex, int offset) {
        state.bookmarks.removeIf(candidate ->
                bookUrl.equals(candidate.bookUrl)
                        && candidate.chapterIndex == chapterIndex
                        && candidate.offset == offset);
    }

    private boolean samePosition(Bookmark left, Bookmark right) {
        return left.chapterIndex == right.chapterIndex
                && left.offset == right.offset
                && left.bookUrl.equals(right.bookUrl);
    }
}
