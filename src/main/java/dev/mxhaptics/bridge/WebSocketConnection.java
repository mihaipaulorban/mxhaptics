package dev.mxhaptics.bridge;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;

final class WebSocketConnection implements HapticConnection {

    private final String url;
    private final WebSocket socket;
    private final Executor executor;
    private final Runnable onClosed;

    private CompletableFuture<?> sendChain = CompletableFuture.completedFuture(null);

    private WebSocketConnection(String url, WebSocket socket, Executor executor, Runnable onClosed) {
        this.url = url;
        this.socket = socket;
        this.executor = executor;
        this.onClosed = onClosed;
    }

    static CompletableFuture<WebSocketConnection> open(Endpoint endpoint, Executor executor, Runnable onClosed)
            throws GeneralSecurityException {
        HttpClient.Builder client = HttpClient.newBuilder().executor(executor);
        if (endpoint.trustAllCertificates()) {
            client.sslContext(insecureSslContext());
        }
        return client.build()
                .newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .buildAsync(URI.create(endpoint.url()), new Listener(onClosed))
                .thenApply(socket -> new WebSocketConnection(endpoint.url(), socket, executor, onClosed));
    }

    @Override
    public synchronized void trigger(int pattern, int intensity) {
        byte[] payload = {(byte) pattern, (byte) intensity};
        sendChain = sendChain
                .thenComposeAsync(ignored -> socket.sendBinary(ByteBuffer.wrap(payload), true), executor)
                .handle((ignored, error) -> {
                    if (error != null) {
                        socket.abort();
                        onClosed.run();
                    }
                    return null;
                });
    }

    @Override
    public void close() {
        socket.sendClose(WebSocket.NORMAL_CLOSURE, "");
    }

    @Override
    public String toString() {
        return url;
    }

    private static SSLContext insecureSslContext() throws GeneralSecurityException {
        TrustManager trustAll = new X509ExtendedTrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) {
            }

            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) {
            }

            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) {
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) {
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        };
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, new TrustManager[]{trustAll}, new SecureRandom());
        return context;
    }

    private record Listener(Runnable onClosed) implements WebSocket.Listener {

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            onClosed.run();
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            onClosed.run();
        }
    }
}
