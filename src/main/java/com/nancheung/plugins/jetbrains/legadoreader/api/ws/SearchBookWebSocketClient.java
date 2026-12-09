package com.nancheung.plugins.jetbrains.legadoreader.api.ws;

import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/**
 * 在线搜书 WebSocket 客户端
 * <p>
 * 阅读服务的搜书接口是 WebSocket，Hutool 不提供客户端实现，
 * 因此使用 JDK 内置 {@link java.net.http.WebSocket}，不引入额外依赖。
 * 鉴权等自定义参数通过握手 Header 传递。
 *
 * @author NanCheung
 */
@Slf4j
public final class SearchBookWebSocketClient implements AutoCloseable {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);

    /**
     * 强制直连
     * JDK HttpClient 默认使用 JVM 的 ProxySelector，而 IDE 会把自己的 HTTP 代理装进去，
     * 会让搜书握手被代理拦截（实测返回 407），因此与 HTTP 层保持一致不走代理
     */
    private static final ProxySelector DIRECT_CONNECTION = new ProxySelector() {
        @Override
        public List<Proxy> select(URI uri) {
            return List.of(Proxy.NO_PROXY);
        }

        @Override
        public void connectFailed(URI uri, SocketAddress address, IOException failure) {
            log.debug("搜书直连失败: {}", uri, failure);
        }
    };

    private final WebSocket webSocket;

    /**
     * 连接终止信号：服务端搜完会主动关闭连接，收到即表示本轮结束
     */
    private final CompletableFuture<Void> termination;

    private SearchBookWebSocketClient(WebSocket webSocket, CompletableFuture<Void> termination) {
        this.webSocket = webSocket;
        this.termination = termination;
    }

    /**
     * 连接是否已终止（正常关闭或出错）
     */
    public boolean isTerminated() {
        return termination.isDone();
    }

    /**
     * 异步建立连接
     *
     * @param wsUrl     形如 ws://host:port/searchBook
     * @param params    自定义参数，作为握手 Header 发送
     * @param onMessage 文本消息回调
     * @param onError   错误回调
     * @return 连接完成后的客户端
     */
    public static CompletableFuture<SearchBookWebSocketClient> connect(
            String wsUrl,
            Map<String, Object> params,
            Consumer<String> onMessage,
            Consumer<Throwable> onError) {

        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .proxy(DIRECT_CONNECTION)
                .build();

        WebSocket.Builder builder = httpClient.newWebSocketBuilder();
        params.forEach((name, value) -> {
            if (name != null && !name.isBlank()) {
                builder.header(name, value == null ? "" : String.valueOf(value));
            }
        });

        CompletableFuture<SearchBookWebSocketClient> connected = new CompletableFuture<>();
        CompletableFuture<Void> termination = new CompletableFuture<>();

        builder.buildAsync(URI.create(wsUrl), new WebSocket.Listener() {

            /**
             * 分片累积缓冲：JDK 会把较长的消息拆成多次 onText 回调，
             * 必须按 last 标志拼接，否则碎片会被当成独立消息解析而全部失败
             */
            private final StringBuilder fragmentBuffer = new StringBuilder();

            @Override
            public void onOpen(WebSocket webSocket) {
                webSocket.request(1);
                connected.complete(new SearchBookWebSocketClient(webSocket, termination));
            }

            @Override
            public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                fragmentBuffer.append(data);

                if (last) {
                    String message = fragmentBuffer.toString();
                    fragmentBuffer.setLength(0);
                    onMessage.accept(message);
                }

                webSocket.request(1);
                return null;
            }

            @Override
            public void onError(WebSocket webSocket, Throwable error) {
                if (!connected.isDone()) {
                    connected.completeExceptionally(error);
                }
                termination.complete(null);
                onError.accept(error);
            }

            @Override
            public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                log.debug("搜书 WebSocket 已关闭: {} {}", statusCode, reason);
                termination.complete(null);
                return null;
            }
        });

        return connected;
    }

    /**
     * 发送文本消息
     */
    public void send(String text) {
        webSocket.sendText(text, true);
    }

    @Override
    public void close() {
        try {
            webSocket.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
        } catch (Exception e) {
            log.debug("关闭搜书 WebSocket 失败", e);
        }
    }
}
