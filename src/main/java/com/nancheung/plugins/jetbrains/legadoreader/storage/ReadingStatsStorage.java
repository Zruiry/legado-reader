package com.nancheung.plugins.jetbrains.legadoreader.storage;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import lombok.NoArgsConstructor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 阅读时长统计存储（Application Service）
 * <p>
 * 按自然日累计阅读秒数，用于「今日 / 本周 / 累计」三个维度的展示。
 * 用列表而非 Map 存放每日记录，避免不同平台版本对 Map 序列化格式的差异
 *
 * @author NanCheung
 */
@Service
@State(name = "LegadoReaderStats", storages = @Storage("nancheung-legadoReader-stats.xml"))
public final class ReadingStatsStorage implements PersistentStateComponent<ReadingStatsStorage.State> {

    /**
     * 单日阅读记录
     */
    @NoArgsConstructor
    public static class DailyRecord {
        /**
         * 日期，格式 yyyy-MM-dd
         */
        public String date = "";

        /**
         * 当日累计阅读秒数
         */
        public long seconds;

        public DailyRecord(String date, long seconds) {
            this.date = date;
            this.seconds = seconds;
        }
    }

    public static class State {
        /**
         * 累计阅读秒数
         */
        public long totalSeconds;

        /**
         * 每日阅读记录
         */
        public List<DailyRecord> daily = new ArrayList<>();

        /**
         * 尚未结算的本次阅读起点（毫秒时间戳），0 表示无进行中的阅读
         */
        public long sessionStartedAt;
    }

    private State state = new State();

    public static ReadingStatsStorage getInstance() {
        return ApplicationManager.getApplication().getService(ReadingStatsStorage.class);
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
     * 开始一段阅读计时（重复调用会先结算上一段）
     *
     * @param now 当前时间戳（毫秒）
     */
    public synchronized void startSession(long now) {
        settle(now);
        state.sessionStartedAt = now;
    }

    /**
     * 结算当前阅读段并落库
     *
     * @param now 当前时间戳（毫秒）
     */
    public synchronized void settle(long now) {
        long startedAt = state.sessionStartedAt;
        state.sessionStartedAt = 0;

        if (startedAt <= 0 || now <= startedAt) {
            return;
        }

        long seconds = (now - startedAt) / 1000;
        if (seconds <= 0) {
            return;
        }

        state.totalSeconds += seconds;
        addToDay(LocalDate.now().toString(), seconds);
    }

    /**
     * 今日阅读秒数
     */
    public synchronized long getTodaySeconds() {
        String today = LocalDate.now().toString();
        return state.daily.stream()
                .filter(record -> today.equals(record.date))
                .mapToLong(record -> record.seconds)
                .sum() + pendingSeconds();
    }

    /**
     * 本周（自然周，周一起）阅读秒数
     */
    public synchronized long getWeekSeconds() {
        LocalDate monday = LocalDate.now().with(DayOfWeek.MONDAY);
        String mondayText = monday.toString();

        return state.daily.stream()
                .filter(record -> record.date != null && record.date.compareTo(mondayText) >= 0)
                .mapToLong(record -> record.seconds)
                .sum() + pendingSeconds();
    }

    /**
     * 累计阅读秒数
     */
    public synchronized long getTotalSeconds() {
        return state.totalSeconds + pendingSeconds();
    }

    /**
     * 清空统计
     */
    public synchronized void reset() {
        state.totalSeconds = 0;
        state.daily.clear();
        state.sessionStartedAt = 0;
    }

    /**
     * 尚未结算的秒数，保证界面显示实时增长
     */
    private long pendingSeconds() {
        long startedAt = state.sessionStartedAt;
        if (startedAt <= 0) {
            return 0;
        }
        long elapsed = (System.currentTimeMillis() - startedAt) / 1000;
        return Math.max(0, elapsed);
    }

    private void addToDay(String date, long seconds) {
        for (DailyRecord record : state.daily) {
            if (date.equals(record.date)) {
                record.seconds += seconds;
                return;
            }
        }
        state.daily.add(new DailyRecord(date, seconds));
    }
}
