package com.nancheung.plugins.jetbrains.legadoreader.api;

import lombok.Getter;
import org.jetbrains.annotations.Nullable;

/**
 * API 调用异常
 * 携带失败分类、请求地址与服务端错误信息，供 UI 生成可操作的错误提示
 *
 * @author NanCheung
 */
@Getter
public class ApiException extends RuntimeException {

    /**
     * 失败原因分类
     */
    public enum Reason {
        /**
         * 无法建立连接
         */
        CONNECT_FAILED,

        /**
         * 请求超时
         */
        TIMEOUT,

        /**
         * TLS 证书不受信任
         */
        TLS_UNTRUSTED,

        /**
         * 协议不匹配（http/https 推断错误）
         */
        PROTOCOL_MISMATCH,

        /**
         * 服务端返回业务失败
         */
        SERVER_ERROR,

        /**
         * 服务端不支持该接口（未部署或版本不匹配）
         */
        UNSUPPORTED,

        /**
         * 其他未分类失败
         */
        UNKNOWN
    }

    private final Reason reason;
    private final String url;

    @Nullable
    private final Integer httpStatus;

    @Nullable
    private final String serverMessage;

    public ApiException(Reason reason, String url, @Nullable String serverMessage, @Nullable Integer httpStatus, Throwable cause) {
        super(buildMessage(reason, url, serverMessage), cause);
        this.reason = reason;
        this.url = url;
        this.serverMessage = serverMessage;
        this.httpStatus = httpStatus;
    }

    public ApiException(Reason reason, String url, @Nullable String serverMessage, Throwable cause) {
        this(reason, url, serverMessage, null, cause);
    }

    /**
     * 生成面向用户的中文提示
     * 证书与协议两类问题附带可操作的处置指引，避免用户只能看到笼统失败
     */
    public String getUserMessage() {
        return switch (reason) {
            case CONNECT_FAILED -> "无法连接到阅读服务：%s%n请确认阅读 APP / 服务器版的 Web 服务已开启，且地址与端口正确。".formatted(url);
            case TIMEOUT -> "请求超时：%s%n服务未在超时时间内响应，请检查网络连通性或稍后重试。".formatted(url);
            case TLS_UNTRUSTED -> "服务器证书不受信任：%s%n请将该证书导入 IDE 所用 JDK 的 truststore 后重试（插件不会跳过证书校验）。".formatted(url);
            case PROTOCOL_MISMATCH -> "协议不匹配：%s%n请确认阅读服务启用的协议（http / https），并在地址栏写明对应前缀后重试。".formatted(url);
            case SERVER_ERROR -> "服务端返回错误：%s".formatted(serverMessage != null ? serverMessage : "未知错误");
            case UNSUPPORTED -> "当前阅读服务不支持该功能：%s%n可能是服务端版本较旧或该接口未部署，相关入口已自动隐藏。".formatted(url);
            case UNKNOWN -> "请求失败：%s%n%s".formatted(url, serverMessage != null ? serverMessage : "");
        };
    }

    private static String buildMessage(Reason reason, String url, @Nullable String serverMessage) {
        return switch (reason) {
            case SERVER_ERROR -> "服务端返回失败: %s".formatted(serverMessage);
            default -> "%s: %s".formatted(reason, url);
        };
    }
}
