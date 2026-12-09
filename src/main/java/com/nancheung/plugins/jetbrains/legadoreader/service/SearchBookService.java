package com.nancheung.plugins.jetbrains.legadoreader.service;

import cn.hutool.core.lang.TypeReference;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.Service;
import com.nancheung.plugins.jetbrains.legadoreader.api.AddressEnum;
import com.nancheung.plugins.jetbrains.legadoreader.api.ApiUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.HttpClientFactory;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.SearchBookResultDTO;
import com.nancheung.plugins.jetbrains.legadoreader.api.ws.SearchBookWebSocketClient;
import com.intellij.util.concurrency.AppExecutorUtil;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * 在线搜书服务（Application Service）
 * <p>
 * 搜书走 WebSocket：每次搜索新建连接、用完即关，避免多窗口共享连接导致的结果串扰。
 * 候选地址依次为「Web 端口 + 1」「配置地址本身」「固定端口 1235」
 *
 * @author NanCheung
 */
@Slf4j
@Service
public final class SearchBookService {

    /**
     * 连接等待上限
     */
    private static final long CONNECT_WAIT_MS = 5_000;

    /**
     * 搜索结果静默期：超过该时长没有新消息即认为本轮结束
     * 服务端按书源逐个回结果，实测批间隔可达 2.2 秒，阈值需明显高于该值以免截断
     */
    private static final long QUIET_PERIOD_MS = 4_000;

    /**
     * 连接关闭后的宽限时间，避免丢弃最后一条消息
     */
    private static final long CLOSE_GRACE_MS = 300;

    /**
     * 单轮搜索最长等待时长
     */
    private static final long MAX_WAIT_MS = 20_000;

    /**
     * 文档中的固定 WS 端口，作为端口推导失败时的兜底
     */
    private static final int FALLBACK_WS_PORT = 1235;

    public static SearchBookService getInstance() {
        return ApplicationManager.getApplication().getService(SearchBookService.class);
    }

    /**
     * 异步搜索
     *
     * @param keyword  搜索关键词
     * @param onResult 增量结果回调（EDT 线程），每次收到新数据都会带上累计结果
     * @param onError  失败回调（EDT 线程）
     */
    public void search(@NotNull String keyword,
                       @NotNull Consumer<List<SearchBookResultDTO>> onResult,
                       @NotNull Consumer<String> onError) {
        CompletableFuture.runAsync(() -> {
            List<String> candidates = candidateUrls();
            if (candidates.isEmpty()) {
                deliver(() -> onError.accept("未配置阅读服务地址，无法搜索。"));
                return;
            }

            String lastError = null;
            for (String wsUrl : candidates) {
                try {
                    // 能握手成功即说明候选地址正确，服务端回空结果属于「搜不到」而非「连不上」
                    int resultCount = searchOn(wsUrl, keyword, onResult);
                    ApiCapabilityService.getInstance().reportSuccess(ApiCapabilityService.Feature.SEARCH);
                    if (resultCount == 0) {
                        deliver(() -> onError.accept("未搜索到相关书籍，请检查该书源分组是否有可用书源。"));
                    }
                    return;
                } catch (Exception e) {
                    lastError = e.getMessage();
                    log.debug("搜书连接失败: {}", wsUrl, e);
                }
            }

            String message = lastError != null ? lastError : "无法连接到搜书服务，请确认阅读服务已开启。";

            // 底层异常多为英文且没有指向性，只记日志；界面提示尝试过的地址，便于核对服务端端口
            log.warn("搜书失败，候选地址 {} 均不可用: {}", candidates, message);
            String tried = String.join("、", candidates);
            deliver(() -> onError.accept("无法连接搜书服务（已尝试 " + tried + "），请确认阅读服务已开启搜书功能。"));
        }, AppExecutorUtil.getAppExecutorService());
    }

    /**
     * 在指定地址上执行一次搜索
     *
     * @return 收集到的结果条数；握手失败会抛出异常，由调用方切换下一个候选地址
     */
    private int searchOn(String wsUrl, String keyword, Consumer<List<SearchBookResultDTO>> onResult) throws Exception {
        // 服务端由接收线程回调，用 AtomicReference 保存最新快照
        AtomicReference<List<SearchBookResultDTO>> latest = new AtomicReference<>(List.of());
        AtomicLong lastArrival = new AtomicLong();

        SearchBookWebSocketClient client = SearchBookWebSocketClient.connect(
                wsUrl,
                HttpClientFactory.customParams(),
                message -> {
                    List<SearchBookResultDTO> parsed = parse(message);
                    if (parsed.isEmpty()) {
                        return;
                    }

                    // 服务端每条消息都是「累计快照」而非增量，必须整体替换，否则结果会成倍重复
                    List<SearchBookResultDTO> snapshot = distinct(parsed);
                    latest.set(snapshot);
                    lastArrival.set(System.currentTimeMillis());
                    deliver(() -> onResult.accept(snapshot));
                },
                error -> log.debug("搜书 WebSocket 错误", error)
        ).get(CONNECT_WAIT_MS, TimeUnit.MILLISECONDS);

        try (client) {
            // 服务端要求 JSON 消息，键名固定为 key
            client.send(JSONUtil.createObj().set("key", keyword).toString());
            awaitResults(lastArrival, client);
        }

        return latest.get().size();
    }

    /**
     * 按 bookUrl 去重，保留首次出现的顺序
     * 同一本书可能被多个书源返回，也可能在同一快照内重复
     */
    private List<SearchBookResultDTO> distinct(List<SearchBookResultDTO> books) {
        Map<String, SearchBookResultDTO> unique = new LinkedHashMap<>();
        for (SearchBookResultDTO book : books) {
            String key = book.getBookUrl() != null && !book.getBookUrl().isBlank()
                    ? book.getBookUrl()
                    : book.getName() + "#" + book.getAuthor();
            unique.putIfAbsent(key, book);
        }
        return List.copyOf(unique.values());
    }

    /**
     * 等待结果：服务端播报完会主动关闭连接，关闭即结束；
     * 兼容不关闭的实现，收到数据后静默一段时间结束，最多等待 MAX_WAIT_MS
     */
    private void awaitResults(AtomicLong lastArrival, SearchBookWebSocketClient client) throws InterruptedException {
        long deadline = System.currentTimeMillis() + MAX_WAIT_MS;

        while (System.currentTimeMillis() < deadline) {
            if (client.isTerminated()) {
                // 关闭回调与最后一条消息可能并发，留一点时间让消息处理完
                Thread.sleep(CLOSE_GRACE_MS);
                return;
            }

            long arrivedAt = lastArrival.get();
            if (arrivedAt > 0 && System.currentTimeMillis() - arrivedAt >= QUIET_PERIOD_MS) {
                return;
            }
            Thread.sleep(100);
        }
    }

    /**
     * 解析服务端消息，兼容数组与逐条对象两种返回形式
     * 单条消息格式异常时返回空列表，不影响已收集的结果
     */
    private List<SearchBookResultDTO> parse(String message) {
        if (message == null || message.isBlank()) {
            return List.of();
        }

        try {
            if (JSONUtil.isTypeJSONArray(message)) {
                JSONArray array = JSONUtil.parseArray(message);
                return JSONUtil.toList(array, SearchBookResultDTO.class);
            }

            if (JSONUtil.isTypeJSONObject(message)) {
                JSONObject object = JSONUtil.parseObj(message);

                // 部分实现把结果包在 data / books 字段中
                for (String key : List.of("data", "books", "list")) {
                    JSONArray nested = object.getJSONArray(key);
                    if (nested != null) {
                        return JSONUtil.toList(nested, SearchBookResultDTO.class);
                    }
                }

                SearchBookResultDTO single = JSONUtil.toBean(message, new TypeReference<SearchBookResultDTO>() {
                }, true);
                return single != null && single.getName() != null ? List.of(single) : List.of();
            }
        } catch (Exception e) {
            log.debug("搜书结果解析失败", e);
        }

        return List.of();
    }

    /**
     * 推导候选 WS 地址
     * 阅读服务的 HTTP 与 WebSocket 是两个独立服务，WebSocket 固定监听 Web 端口 + 1，
     * 因此优先该端口；若用户用反向代理把二者收敛到同一端口，再退化为配置地址本身
     */
    private List<String> candidateUrls() {
        String base = ApiUtil.resolveBaseUrl();
        URI uri = URI.create(base);

        String host = uri.getHost();
        if (host == null) {
            return List.of();
        }

        String scheme = "https".equalsIgnoreCase(uri.getScheme()) ? "wss" : "ws";

        Set<Integer> ports = new LinkedHashSet<>();
        if (uri.getPort() > 0) {
            ports.add(uri.getPort() + 1);
            ports.add(uri.getPort());
        }
        ports.add(FALLBACK_WS_PORT);

        List<String> urls = new ArrayList<>(ports.size());
        for (Integer port : ports) {
            urls.add("%s://%s:%d%s".formatted(scheme, host, port, AddressEnum.SEARCH_BOOK.getAddress()));
        }

        return urls;
    }

    private void deliver(Runnable action) {
        ApplicationManager.getApplication().invokeLater(action);
    }
}
