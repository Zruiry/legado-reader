package com.nancheung.plugins.jetbrains.legadoreader.api;

import cn.hutool.core.lang.TypeReference;
import cn.hutool.core.util.URLUtil;
import cn.hutool.json.JSONUtil;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookChapterDTO;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookDTO;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.BookProgressDTO;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.R;
import com.nancheung.plugins.jetbrains.legadoreader.api.dto.ReplaceRuleDTO;
import com.nancheung.plugins.jetbrains.legadoreader.manager.ReadingSessionManager;
import com.nancheung.plugins.jetbrains.legadoreader.service.ApiCapabilityService;
import com.nancheung.plugins.jetbrains.legadoreader.storage.AddressHistoryStorage;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * API 工具
 * 统一处理地址拼接、协议回退、响应校验与异常转换
 * <p>
 * 所有方法都会抛出 {@link ApiException}，调用方按 {@code reason} 决定降级方式
 *
 * @author NanCheung
 */
@Slf4j
@UtilityClass
public class ApiUtil {

    /**
     * 记录未显式写协议但实测需走 https 的地址，避免后续每次请求都先失败一次
     */
    private static final Set<String> HTTPS_PREFERRED = ConcurrentHashMap.newKeySet();

    // ==================== 读取接口 ====================

    /**
     * 获取书架目录列表
     */
    public List<BookDTO> getBookshelf() {
        return get(AddressEnum.GET_BOOKSHELF, null, new TypeReference<R<List<BookDTO>>>() {
        });
    }

    /**
     * 获取章节目录列表
     */
    public List<BookChapterDTO> getChapterList(@NotNull String bookUrl) {
        return get(AddressEnum.GET_CHAPTER_LIST, query("url", bookUrl), new TypeReference<R<List<BookChapterDTO>>>() {
        });
    }

    /**
     * 获取正文内容
     */
    public String getBookContent(@NotNull String bookUrl, int bookIndex) {
        return get(AddressEnum.GET_BOOK_CONTENT, query("url", bookUrl, "index", bookIndex), new TypeReference<R<String>>() {
        });
    }

    /**
     * 获取替换规则（原始数据，结构随服务端版本变化，不做强类型解析）
     */
    @Nullable
    public String getReplaceRules() {
        try {
            Object data = get(AddressEnum.GET_REPLACE_RULES, null, new TypeReference<R<Object>>() {
            });
            ApiCapabilityService.getInstance().reportSuccess(ApiCapabilityService.Feature.REPLACE_RULE);
            return data == null ? null : JSONUtil.toJsonStr(data);
        } catch (ApiException e) {
            ApiCapabilityService.getInstance().reportFailure(ApiCapabilityService.Feature.REPLACE_RULE, e);
            throw e;
        }
    }

    /**
     * 获取书源（原始数据，用于导入导出）
     */
    @Nullable
    public String getBookSources() {
        Object data = get(AddressEnum.GET_BOOK_SOURCES, null, new TypeReference<R<Object>>() {
        });
        return data == null ? null : JSONUtil.toJsonStr(data);
    }

    /**
     * 服务端执行单条替换规则，返回处理后的文本
     * <p>
     * 服务端要求 {@code rule} 是 ReplaceRule 结构（或其 JSON 串），只传 pattern 会被判为「格式不对」
     *
     * @param rule 待测规则
     * @param text 待处理文本
     * @return 服务端处理后的文本
     */
    @Nullable
    public String testReplaceRule(@NotNull ReplaceRuleDTO rule, @NotNull String text) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("rule", JSONUtil.toJsonStr(rule));
        body.put("text", text);

        return post(AddressEnum.TEST_REPLACE_RULE, body, new TypeReference<R<String>>() {
        });
    }

    // ==================== 写入接口 ====================

    /**
     * 保存阅读进度
     */
    public void saveBookProgress(@NotNull String author, @NotNull String name, int index, @Nullable String title, int durChapterPos) {
        BookDTO book = ReadingSessionManager.getInstance().getCurrentBook();

        BookProgressDTO bookProgressDTO = BookProgressDTO.builder()
                .author(author)
                .name(name)
                .durChapterIndex(index)
                .durChapterTitle(title)
                .durChapterTime(System.currentTimeMillis())
                .durChapterPos(durChapterPos)
                .url(book != null ? book.getBookUrl() : null)
                .index(index)
                .build();

        post(AddressEnum.SAVE_BOOK_PROGRESS, bookProgressDTO, new TypeReference<R<Object>>() {
        });
    }

    /**
     * 保存书籍（加入书架 / 更新目录）
     */
    public void saveBook(@NotNull BookDTO book) {
        try {
            post(AddressEnum.SAVE_BOOK, book, new TypeReference<R<Object>>() {
            });
            ApiCapabilityService.getInstance().reportSuccess(ApiCapabilityService.Feature.WRITE);
        } catch (ApiException e) {
            ApiCapabilityService.getInstance().reportFailure(ApiCapabilityService.Feature.WRITE, e);
            throw e;
        }
    }

    /**
     * 从书架移除书籍
     */
    public void deleteBook(@NotNull BookDTO book) {
        try {
            post(AddressEnum.DELETE_BOOK, book, new TypeReference<R<Object>>() {
            });
            ApiCapabilityService.getInstance().reportSuccess(ApiCapabilityService.Feature.WRITE);
        } catch (ApiException e) {
            ApiCapabilityService.getInstance().reportFailure(ApiCapabilityService.Feature.WRITE, e);
            throw e;
        }
    }

    /**
     * 保存书源
     *
     * @param sourcesJson 书源 JSON 文本
     */
    public void saveBookSources(@NotNull String sourcesJson) {
        post(AddressEnum.SAVE_BOOK_SOURCES, parseJsonBody(sourcesJson), new TypeReference<R<Object>>() {
        });
    }

    /**
     * 删除书源
     *
     * @param sourcesJson 待删除书源的 JSON 文本
     */
    public void deleteBookSources(@NotNull String sourcesJson) {
        post(AddressEnum.DELETE_BOOK_SOURCES, parseJsonBody(sourcesJson), new TypeReference<R<Object>>() {
        });
    }

    // ==================== 二进制资源 ====================

    /**
     * 下载书籍封面
     *
     * @param path 封面路径（来自书籍的 coverUrl / customCoverUrl）
     */
    public byte[] downloadCover(@NotNull String path) {
        String url = buildUrl(resolveBaseUrl(), AddressEnum.COVER.getAddress(), query("path", path));
        try {
            byte[] data = HttpClientFactory.getBytes(url);
            ApiCapabilityService.getInstance().reportSuccess(ApiCapabilityService.Feature.COVER);
            return data;
        } catch (ApiException e) {
            ApiCapabilityService.getInstance().reportFailure(ApiCapabilityService.Feature.COVER, e);
            throw e;
        }
    }

    /**
     * 下载正文插图
     * <p>
     * 服务端按「书址 + 图片地址」定位插图：{@code url} 是书籍地址，{@code path} 才是图片地址，
     * 两者写反时服务端会返回「图片链接为空」而拿不到图片
     *
     * @param bookUrl   书籍地址（当前阅读的书籍）
     * @param imagePath 图片原始地址（正文中的图片标记内容）
     * @param width     目标宽度（可选，服务端按该宽度缩放）
     */
    public byte[] downloadImage(@NotNull String bookUrl, @NotNull String imagePath, @Nullable Integer width) {
        Map<String, Object> params = query("url", bookUrl, "path", imagePath);
        if (width != null && width > 0) {
            params.put("width", width);
        }

        String requestUrl = buildUrl(resolveBaseUrl(), AddressEnum.IMAGE.getAddress(), params);
        try {
            byte[] data = HttpClientFactory.getBytes(requestUrl);
            ApiCapabilityService.getInstance().reportSuccess(ApiCapabilityService.Feature.IMAGE);
            return data;
        } catch (ApiException e) {
            ApiCapabilityService.getInstance().reportFailure(ApiCapabilityService.Feature.IMAGE, e);
            throw e;
        }
    }

    // ==================== 地址解析 ====================

    /**
     * 获取已规范化（含协议回退结果）的服务基础地址
     * 供 WebSocket 等非 HTTP 调用方复用同一套地址解析规则
     */
    @NotNull
    public String resolveBaseUrl() {
        String raw = AddressHistoryStorage.getInstance().getMostRecent();
        if (raw == null || raw.isBlank()) {
            throw new ApiException(ApiException.Reason.CONNECT_FAILED, "(未配置地址)",
                    "请先在地址栏填写阅读服务地址", null);
        }

        String normalized = AddressNormalizer.normalize(raw);
        if (AddressNormalizer.hasExplicitScheme(raw)) {
            return normalized;
        }
        return HTTPS_PREFERRED.contains(raw) ? AddressNormalizer.toHttps(normalized) : normalized;
    }

    /**
     * 拼接请求地址
     */
    public String buildUrl(@NotNull String base, @NotNull String path, @Nullable Map<String, Object> query) {
        StringBuilder builder = new StringBuilder(base).append(path);

        if (query == null || query.isEmpty()) {
            return builder.toString();
        }

        boolean first = true;
        for (Map.Entry<String, Object> entry : query.entrySet()) {
            if (entry.getValue() == null) {
                continue;
            }
            builder.append(first ? '?' : '&');
            first = false;
            builder.append(entry.getKey()).append('=').append(URLUtil.encodeAll(String.valueOf(entry.getValue())));
        }

        return builder.toString();
    }

    /**
     * 清空协议探测结果（地址变更时调用）
     */
    public void resetProtocolCache() {
        HTTPS_PREFERRED.clear();
    }

    // ==================== 内部实现 ====================

    /**
     * GET 并解析响应，返回业务数据
     */
    private <T> T get(AddressEnum endpoint, @Nullable Map<String, Object> query, TypeReference<R<T>> type) {
        return withProtocolFallback(base -> {
            String url = buildUrl(base, endpoint.getAddress(), query);
            return parse(HttpClientFactory.get(url), type, url);
        });
    }

    /**
     * POST 并解析响应，返回业务数据
     */
    private <T> T post(AddressEnum endpoint, @Nullable Object body, TypeReference<R<T>> type) {
        return withProtocolFallback(base -> {
            String url = buildUrl(base, endpoint.getAddress(), null);
            return parse(HttpClientFactory.postJson(url, body), type, url);
        });
    }

    /**
     * 未显式写协议时先按 http 请求，连接失败再回退 https 重试一次
     * 显式写了协议则完全按用户输入请求，不做推断
     */
    private <T> T withProtocolFallback(Function<String, T> requester) {
        String raw = AddressHistoryStorage.getInstance().getMostRecent();
        if (raw == null || raw.isBlank()) {
            throw new ApiException(ApiException.Reason.CONNECT_FAILED, "(未配置地址)",
                    "请先在地址栏填写阅读服务地址", null);
        }

        String normalized = AddressNormalizer.normalize(raw);

        if (AddressNormalizer.hasExplicitScheme(raw)) {
            return requester.apply(normalized);
        }

        boolean preferHttps = HTTPS_PREFERRED.contains(raw);
        String primary = preferHttps ? AddressNormalizer.toHttps(normalized) : normalized;

        try {
            return requester.apply(primary);
        } catch (ApiException e) {
            if (e.getReason() != ApiException.Reason.CONNECT_FAILED && e.getReason() != ApiException.Reason.TIMEOUT) {
                throw e;
            }

            String fallback = preferHttps ? AddressNormalizer.toHttp(normalized) : AddressNormalizer.toHttps(normalized);
            try {
                T result = requester.apply(fallback);
                if (preferHttps) {
                    HTTPS_PREFERRED.remove(raw);
                } else {
                    HTTPS_PREFERRED.add(raw);
                }
                log.info("地址 {} 已确认使用 {} 协议", raw, preferHttps ? "http" : "https");
                return result;
            } catch (ApiException ignored) {
                // 两种协议都失败，保留原始失败原因并提示用户补全地址
                throw new ApiException(ApiException.Reason.PROTOCOL_MISMATCH, primary,
                        "http 与 https 均无法连接：" + e.getMessage(), e);
            }
        }
    }

    /**
     * 校验响应结构，把业务失败转换为异常
     */
    private <T> T parse(@Nullable String body, TypeReference<R<T>> type, String url) {
        if (body == null || body.isBlank()) {
            throw new ApiException(ApiException.Reason.SERVER_ERROR, url, "响应内容为空", null);
        }

        R<T> response;
        try {
            response = JSONUtil.toBean(body, type, true);
        } catch (Exception e) {
            throw new ApiException(ApiException.Reason.SERVER_ERROR, url, "响应解析失败：" + truncate(body), null, e);
        }

        // 部分部署形态不返回 isSuccess，仅在明确为 false 时判定失败
        if (response == null) {
            throw new ApiException(ApiException.Reason.SERVER_ERROR, url, "响应解析失败：" + truncate(body), null);
        }
        if (Boolean.FALSE.equals(response.getIsSuccess())) {
            String errorMsg = response.getErrorMsg();
            throw new ApiException(ApiException.Reason.SERVER_ERROR, url,
                    errorMsg != null && !errorMsg.isBlank() ? errorMsg : "服务端返回失败", null);
        }

        return response.getData();
    }

    private Object parseJsonBody(String json) {
        try {
            return JSONUtil.parse(json);
        } catch (Exception e) {
            throw new ApiException(ApiException.Reason.UNKNOWN, "(本地解析)", "JSON 格式无效", e);
        }
    }

    private Map<String, Object> query(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            map.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
        }
        return map;
    }

    private String truncate(String text) {
        return text.length() > 200 ? text.substring(0, 200) + "..." : text;
    }
}
