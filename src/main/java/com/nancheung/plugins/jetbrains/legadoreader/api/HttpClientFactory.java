package com.nancheung.plugins.jetbrains.legadoreader.api;

import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.nancheung.plugins.jetbrains.legadoreader.storage.PluginSettingsStorage;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import java.io.EOFException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.Proxy;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * HTTP 客户端工厂
 * 统一收敛连接/读取超时、自定义参数注入与异常分类，避免各处裸调 Hutool 造成行为不一致
 *
 * @author NanCheung
 */
@Slf4j
@UtilityClass
public class HttpClientFactory {

    /**
     * 强制直连
     * IDE 会把自身的 HTTP 代理写入 JVM 全局代理属性，而阅读服务通常是本机或局域网自建服务，
     * 经 IDE 代理转发会出现代理认证失败或空响应，因此不走系统代理
     */
    private static final Proxy DIRECT_CONNECTION = Proxy.NO_PROXY;

    /**
     * 判定为「JSON 错误响应」的字节上限，正常图片远大于该值
     */
    private static final int JSON_ERROR_MAX_BYTES = 4 * 1024;

    /**
     * 连接超时：局域网内的阅读服务正常握手应在 1 秒内完成
     */
    private static final int CONNECT_TIMEOUT_MS = 3_000;

    /**
     * 读取超时：章节正文与图片体积有限，10 秒足够
     */
    private static final int READ_TIMEOUT_MS = 10_000;

    /**
     * GET 请求，返回响应体文本
     */
    public static String get(@NotNull String url) {
        try (HttpResponse response = createGet(url).execute()) {
            return readBody(response, url);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw wrap(e, url);
        }
    }

    /**
     * POST JSON 请求，返回响应体文本
     * 自定义参数以表单形式随请求发送，请求体为 JSON
     */
    public static String postJson(@NotNull String url, @Nullable Object body) {
        try (HttpResponse response = createPost(url)
                .form(customParams())
                .body(JSONUtil.toJsonStr(body))
                .execute()) {
            return readBody(response, url);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw wrap(e, url);
        }
    }

    /**
     * GET 请求，返回二进制响应体（用于封面与插图）
     */
    public static byte[] getBytes(@NotNull String url) {
        try (HttpResponse response = createGet(url).execute()) {
            int status = response.getStatus();
            if (status == 404 || status == 501) {
                throw new ApiException(ApiException.Reason.UNSUPPORTED, url, "HTTP " + status, status, null);
            }
            if (status >= 400) {
                throw new ApiException(ApiException.Reason.SERVER_ERROR, url,
                        "HTTP " + status, status, null);
            }

            byte[] data = response.bodyBytes();
            ApiException serverError = jsonErrorResponse(data, url);
            if (serverError != null) {
                throw serverError;
            }
            return data;
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw wrap(e, url);
        }
    }

    /**
     * 识别「接口以 HTTP 200 返回的 JSON 错误」
     * <p>
     * 图片接口出错时返回的是 {@code {"isSuccess":false,"errorMsg":"..."}}，
     * 若当作图片字节交给解码器只会得到一句「解码失败」，真实原因被吞掉
     *
     * @return 服务端错误响应，非错误响应返回 null
     */
    private static ApiException jsonErrorResponse(byte[] data, String url) {
        // 错误响应很小，据此避免为正常图片做无谓的解析
        if (data == null || data.length == 0 || data.length > JSON_ERROR_MAX_BYTES) {
            return null;
        }

        String text = new String(data, StandardCharsets.UTF_8).trim();
        if (!text.startsWith("{")) {
            return null;
        }

        try {
            JSONObject json = JSONUtil.parseObj(text);
            if (!Boolean.FALSE.equals(json.getBool("isSuccess"))) {
                return null;
            }
            String errorMsg = json.getStr("errorMsg");
            return new ApiException(ApiException.Reason.SERVER_ERROR, url,
                    errorMsg != null && !errorMsg.isBlank() ? errorMsg : "服务端返回失败", null, null);
        } catch (Exception e) {
            log.debug("二进制接口返回了无法解析的 JSON: {}", url, e);
            return null;
        }
    }

    /**
     * 创建带统一超时的 GET 请求
     * 与浏览器一致地跟随重定向，服务端返回 3xx 时不会只拿到空响应
     */
    private static HttpRequest createGet(@NotNull String url) {
        return HttpUtil.createGet(url)
                .setConnectionTimeout(CONNECT_TIMEOUT_MS)
                .setReadTimeout(READ_TIMEOUT_MS)
                .setProxy(DIRECT_CONNECTION)
                .setFollowRedirects(true)
                .form(customParams());
    }

    /**
     * 创建带统一超时的 POST 请求
     */
    private static HttpRequest createPost(@NotNull String url) {
        return HttpUtil.createPost(url)
                .setConnectionTimeout(CONNECT_TIMEOUT_MS)
                .setReadTimeout(READ_TIMEOUT_MS)
                .setProxy(DIRECT_CONNECTION)
                .setFollowRedirects(true);
    }

    /**
     * 解析自定义 API 参数
     * 只过滤空参数名，参数值允许为空
     */
    public static Map<String, Object> customParams() {
        List<PluginSettingsStorage.CustomParam> params =
                PluginSettingsStorage.getInstance().getState().apiCustomParams;

        return params.stream()
                .filter(p -> p.name != null && !p.name.trim().isEmpty())
                .collect(Collectors.toMap(
                        p -> p.name,
                        p -> p.value != null ? p.value : "",
                        (a, b) -> b,
                        LinkedHashMap::new
                ));
    }

    private static String readBody(HttpResponse response, String url) {
        int status = response.getStatus();
        String body = response.body();

        if (status == 404 || status == 501) {
            // 接口不存在，属于能力缺失而非临时故障，调用方据此隐藏入口
            throw new ApiException(ApiException.Reason.UNSUPPORTED, url, "HTTP " + status, status, null);
        }

        if (status >= 400) {
            throw new ApiException(ApiException.Reason.SERVER_ERROR, url,
                    "HTTP " + status + (body == null || body.isBlank() ? "" : "：" + truncate(body)), status, null);
        }

        if (body == null || body.isBlank()) {
            // 空响应多由中间层（代理 / 反向代理）截断导致，带上状态码便于定位
            throw new ApiException(ApiException.Reason.SERVER_ERROR, url,
                    "HTTP " + status + " 响应内容为空", status, null);
        }

        return body;
    }

    private static String truncate(String text) {
        return text.length() > 200 ? text.substring(0, 200) + "..." : text;
    }

    /**
     * 把底层异常按可处置性分类，供 UI 输出具体提示
     */
    private static ApiException wrap(Exception e, String url) {
        ApiException.Reason reason = classify(e);
        return new ApiException(reason, url, e.getMessage(), e);
    }

    private static ApiException.Reason classify(Throwable throwable) {
        boolean timeout = false;
        boolean connectFailed = false;

        for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
            if (cause instanceof CertificateException) {
                return ApiException.Reason.TLS_UNTRUSTED;
            }
            if (cause instanceof SSLHandshakeException) {
                return isTlsEndpoint(cause) ? ApiException.Reason.TLS_UNTRUSTED
                        : ApiException.Reason.PROTOCOL_MISMATCH;
            }
            if (cause instanceof SSLException) {
                return ApiException.Reason.TLS_UNTRUSTED;
            }
            if (cause instanceof SocketTimeoutException) {
                timeout = true;
            }
            if (cause instanceof ConnectException
                    || cause instanceof UnknownHostException
                    || cause instanceof NoRouteToHostException) {
                connectFailed = true;
            }
        }

        if (timeout) {
            return ApiException.Reason.TIMEOUT;
        }
        if (connectFailed) {
            return ApiException.Reason.CONNECT_FAILED;
        }
        return ApiException.Reason.UNKNOWN;
    }

    /**
     * 握手中断是否由「对端端口只提供 HTTP」引起
     * 这类失败会被 JDK 包成 SSLHandshakeException，但与证书是否受信任无关
     *
     * @return true 表示对端确实是 TLS 服务，失败原因是证书问题
     */
    private static boolean isTlsEndpoint(Throwable handshakeFailure) {
        String message = handshakeFailure.getMessage();
        if (message != null
                && (message.contains("Remote host terminated the handshake")
                || message.contains("Unsupported or unrecognized SSL message"))) {
            return false;
        }

        for (Throwable cause = handshakeFailure.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof EOFException) {
                return false;
            }
        }

        return true;
    }
}
