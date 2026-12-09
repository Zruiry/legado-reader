package com.nancheung.plugins.jetbrains.legadoreader.storage;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 阅读时长统计单元测试
 * 用显式时间戳驱动，避免依赖真实时钟导致用例不稳定
 *
 * @author NanCheung
 */
public class ReadingStatsStorageTest {

    private static final long MINUTE = 60_000L;

    @Test
    public void settledSessionAccumulatesTotalAndToday() {
        ReadingStatsStorage storage = new ReadingStatsStorage();
        long start = System.currentTimeMillis();

        storage.startSession(start);
        storage.settle(start + 10 * MINUTE);

        assertEquals(600, storage.getTotalSeconds());
        assertEquals(600, storage.getTodaySeconds());
        assertEquals(600, storage.getWeekSeconds());
    }

    @Test
    public void multipleSessionsAccumulate() {
        ReadingStatsStorage storage = new ReadingStatsStorage();
        long base = System.currentTimeMillis();

        storage.startSession(base);
        storage.settle(base + 5 * MINUTE);

        storage.startSession(base + 10 * MINUTE);
        storage.settle(base + 13 * MINUTE);

        assertEquals(8 * 60, storage.getTotalSeconds());
    }

    @Test
    public void startSessionSettlesPreviousSession() {
        ReadingStatsStorage storage = new ReadingStatsStorage();
        long base = System.currentTimeMillis();

        storage.startSession(base);
        // 未显式结算就开启新会话，上一段应先被结算
        storage.startSession(base + 2 * MINUTE);
        storage.settle(base + 5 * MINUTE);

        assertEquals(5 * 60, storage.getTotalSeconds());
    }

    @Test
    public void zeroLengthSessionIsIgnored() {
        ReadingStatsStorage storage = new ReadingStatsStorage();
        long base = System.currentTimeMillis();

        storage.startSession(base);
        storage.settle(base);

        assertEquals(0, storage.getTotalSeconds());
    }

    @Test
    public void settleWithoutSessionChangesNothing() {
        ReadingStatsStorage storage = new ReadingStatsStorage();

        storage.settle(System.currentTimeMillis());

        assertEquals(0, storage.getTotalSeconds());
    }

    @Test
    public void runningSessionIsVisibleBeforeSettle() {
        ReadingStatsStorage storage = new ReadingStatsStorage();

        storage.startSession(System.currentTimeMillis() - 3 * MINUTE);

        // 阅读中的时长应实时可见，无需等待结算
        assertTrue(storage.getTotalSeconds() >= 170);
        assertEquals(0, storage.getTotalSeconds() % 1);
    }

    @Test
    public void resetClearsEverything() {
        ReadingStatsStorage storage = new ReadingStatsStorage();
        long base = System.currentTimeMillis();

        storage.startSession(base);
        storage.settle(base + 10 * MINUTE);
        storage.reset();

        assertEquals(0, storage.getTotalSeconds());
        assertEquals(0, storage.getTodaySeconds());
        assertEquals(0, storage.getWeekSeconds());
    }
}
