package com.nancheung.plugins.jetbrains.legadoreader.api;

import lombok.experimental.UtilityClass;
import org.jetbrains.annotations.Nullable;

import java.util.regex.Pattern;

/**
 * 阅读服务地址规范化工具
 * <p>
 * 处理三种等价写法：{@code host:port}、{@code http://host:port}、{@code http://host:port/}，
 * 避免拼接出的请求 URL 因协议缺失或多余斜杠而失败
 *
 * @author NanCheung
 */
@UtilityClass
public class AddressNormalizer {

    /**
     * 匹配显式协议前缀（必须以 :// 结尾，避免把 host:port 中的端口误判为协议）
     */
    private static final Pattern SCHEME_PATTERN = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.\\-]*://");

    private static final String DEFAULT_SCHEME = "http://";

    /**
     * 规范化地址：去空白、补默认协议、去尾部斜杠
     *
     * @return 规范化后的地址；输入为空时原样返回
     */
    @Nullable
    public static String normalize(@Nullable String raw) {
        if (raw == null) {
            return null;
        }

        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return trimmed;
        }

        String result = hasExplicitScheme(trimmed) ? trimmed : DEFAULT_SCHEME + trimmed;

        // 去掉尾部斜杠，避免与端点路径拼接出 //；协议分隔符本身需保留
        int schemeEnd = result.indexOf("://") + 3;
        while (result.length() > schemeEnd && result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }

        return result;
    }

    /**
     * 地址是否显式写了协议
     */
    public static boolean hasExplicitScheme(@Nullable String raw) {
        return raw != null && SCHEME_PATTERN.matcher(raw.trim()).find();
    }

    /**
     * 切换为 http 协议
     *
     * @return 切换后的地址；无协议时先补齐再切换
     */
    @Nullable
    public static String toHttp(@Nullable String raw) {
        return replaceScheme(raw, "http://");
    }

    /**
     * 切换为 https 协议
     *
     * @return 切换后的地址；无协议时先补齐再切换
     */
    @Nullable
    public static String toHttps(@Nullable String raw) {
        return replaceScheme(raw, "https://");
    }

    @Nullable
    private static String replaceScheme(@Nullable String raw, String scheme) {
        String normalized = normalize(raw);
        if (normalized == null || normalized.isEmpty()) {
            return normalized;
        }

        int index = normalized.indexOf("://");
        if (index < 0) {
            return scheme + normalized;
        }

        return scheme + normalized.substring(index + 3);
    }
}
