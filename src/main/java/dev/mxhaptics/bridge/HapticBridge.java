package dev.mxhaptics.bridge;

import dev.mxhaptics.MxHapticsClient;
import dev.mxhaptics.config.ConfigManager;

import java.nio.file.AccessDeniedException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class HapticBridge {

    private static final long BACKOFF_MIN_SECONDS = 1;

    private final ScheduledExecutorService executor =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread t = new Thread(runnable, "mxhaptics-bridge");
                t.setDaemon(true);
                return t;
            });

    private final AtomicBoolean shuttingDown = new AtomicBoolean(false);

    private volatile HapticConnection connection;

    private Endpoint endpoint;
    private ScheduledFuture<?> retry;
    private int attempt;
    private long backoffSeconds = BACKOFF_MIN_SECONDS;
    private boolean unavailableLogged;

    public void start() {
        executor.execute(this::connect);
    }

    public void applyConfig() {
        executor.execute(() -> {
            HapticConnection current = connection;
            if (current != null) {
                if (Endpoint.from(ConfigManager.get()).equals(endpoint)) {
                    return;
                }
                connection = null;
                current.close();
            }
            backoffSeconds = BACKOFF_MIN_SECONDS;
            unavailableLogged = false;
            connect();
        });
    }

    public void shutdown() {
        shuttingDown.set(true);
        HapticConnection current = connection;
        connection = null;
        if (current != null) {
            current.close();
        }
        executor.shutdown();
    }

    public boolean isConnected() {
        return connection != null;
    }

    public void trigger(int pattern, int intensity) {
        HapticConnection current = connection;
        if (current != null) {
            current.trigger(
                    Math.max(0, Math.min(15, pattern)),
                    Math.max(0, Math.min(100, intensity)));
        }
    }

    private void connect() {
        if (shuttingDown.get()) {
            return;
        }
        if (retry != null) {
            retry.cancel(false);
            retry = null;
        }
        Endpoint target = Endpoint.from(ConfigManager.get());
        endpoint = target;
        int id = ++attempt;
        open(target, () -> onClosed(id)).whenCompleteAsync((opened, error) -> {
            if (id != attempt || shuttingDown.get()) {
                if (opened != null) {
                    opened.close();
                }
                return;
            }
            if (error != null) {
                onConnectFailed(target, error);
                return;
            }
            connection = opened;
            backoffSeconds = BACKOFF_MIN_SECONDS;
            unavailableLogged = false;
            MxHapticsClient.LOGGER.info("[mxhaptics] connected to {}", opened);
        }, executor);
    }

    private CompletableFuture<? extends HapticConnection> open(Endpoint target, Runnable onClosed) {
        try {
            if (target.direct()) {
                return CompletableFuture.completedFuture(
                        LinuxHidConnection.open(Path.of("/sys/class/hidraw"), Path.of("/dev"), executor, onClosed));
            }
            return WebSocketConnection.open(target, executor, onClosed);
        } catch (Exception e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    private void onClosed(int id) {
        if (shuttingDown.get()) {
            return;
        }
        executor.execute(() -> {
            if (id != attempt) {
                return;
            }
            attempt++;
            connection = null;
            MxHapticsClient.LOGGER.info("[mxhaptics] connection lost, reconnecting");
            scheduleReconnect();
        });
    }

    private void onConnectFailed(Endpoint target, Throwable error) {
        if (!unavailableLogged) {
            unavailableLogged = true;
            Throwable cause = error instanceof CompletionException && error.getCause() != null
                    ? error.getCause() : error;
            if (cause instanceof AccessDeniedException denied) {
                MxHapticsClient.LOGGER.warn(
                        "[mxhaptics] no permission to open {}, add the udev rule from the README",
                        denied.getFile());
            } else if (target.direct()) {
                MxHapticsClient.LOGGER.info(
                        "[mxhaptics] MX Master 4 not found, retrying in the background");
            } else {
                MxHapticsClient.LOGGER.info(
                        "[mxhaptics] haptic bridge unavailable at {} (is Logi Options+ running "
                                + "with HapticWeb?), retrying in the background", target.url());
            }
            MxHapticsClient.LOGGER.debug("[mxhaptics] connection failed", cause);
        }
        scheduleReconnect();
    }

    private void scheduleReconnect() {
        if (shuttingDown.get()) {
            return;
        }
        long delay = Math.min(backoffSeconds, endpoint.maxBackoffSeconds());
        backoffSeconds = delay * 2;
        retry = executor.schedule(this::connect, delay, TimeUnit.SECONDS);
    }
}
