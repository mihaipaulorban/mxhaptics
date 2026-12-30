package dev.mxhaptics.bridge;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

final class LinuxHidConnection implements HapticConnection {

    private static final int LOGITECH = 0x046D;
    private static final int BOLT_RECEIVER = 0xC548;

    private static final byte SHORT_REPORT = 0x10;
    private static final byte LONG_REPORT = 0x11;
    private static final int LONG_REPORT_LENGTH = 20;
    private static final int SOFTWARE_ID = 0x0D;
    private static final long REPLY_TIMEOUT_MS = 1500;

    private static final int DIRECT_DEVICE = 0xFF;
    private static final int RECEIVER_SLOTS = 6;

    private static final int HAPTIC_FEATURE = 0x19B0;
    private static final int GET_FEATURE = 0;
    private static final int PLAY_WAVEFORM = 4;

    private static final int[] WAVEFORMS = {
            0x02, 0x00, 0x0C, 0x03, 0x0B, 0x0E, 0x04, 0x07,
            0x0D, 0x01, 0x0A, 0x05, 0x09, 0x06, 0x08, 0x1B
    };

    private static final Set<String> WITHOUT_HAPTICS = new HashSet<>();

    private final Path node;
    private final FileChannel input;
    private final FileChannel output;
    private final Executor executor;
    private final Runnable onClosed;

    private final BlockingQueue<byte[]> replies = new ArrayBlockingQueue<>(32);
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private int device;
    private int hapticIndex;

    private LinuxHidConnection(Path node, Executor executor, Runnable onClosed) throws IOException {
        this.node = node;
        this.executor = executor;
        this.onClosed = onClosed;
        this.input = FileChannel.open(node, StandardOpenOption.READ);
        try {
            this.output = FileChannel.open(node, StandardOpenOption.WRITE);
        } catch (IOException e) {
            input.close();
            throw e;
        }
        Thread reader = new Thread(this::readReports, "mxhaptics-hid");
        reader.setDaemon(true);
        reader.start();
    }

    static LinuxHidConnection open(Path sysfs, Path dev, Executor executor, Runnable onClosed)
            throws IOException, InterruptedException {
        AccessDeniedException denied = null;
        try (DirectoryStream<Path> nodes = Files.newDirectoryStream(sysfs)) {
            for (Path entry : nodes) {
                int product = logitechProduct(entry.resolve("device"));
                if (product < 0) {
                    continue;
                }
                try {
                    LinuxHidConnection connection = new LinuxHidConnection(
                            dev.resolve(entry.getFileName().toString()), executor, onClosed);
                    String hidId = entry.resolve("device").toRealPath().getFileName().toString();
                    if (connection.findMouse(hidId, product == BOLT_RECEIVER)) {
                        return connection;
                    }
                    connection.close();
                } catch (AccessDeniedException e) {
                    denied = e;
                } catch (IOException ignored) {
                }
            }
        }
        if (denied != null) {
            throw denied;
        }
        throw new NoSuchFileException("MX Master 4");
    }

    private static int logitechProduct(Path hidDevice) {
        try {
            for (String line : Files.readAllLines(hidDevice.resolve("uevent"))) {
                if (!line.startsWith("HID_ID=")) {
                    continue;
                }
                String[] id = line.substring("HID_ID=".length()).split(":");
                if (id.length != 3 || Integer.parseInt(id[1], 16) != LOGITECH) {
                    return -1;
                }
                byte[] descriptor = Files.readAllBytes(hidDevice.resolve("report_descriptor"));
                return declaresLongReport(descriptor) ? Integer.parseInt(id[2], 16) : -1;
            }
        } catch (IOException | NumberFormatException ignored) {
        }
        return -1;
    }

    private static boolean declaresLongReport(byte[] descriptor) {
        for (int i = 0; i + 1 < descriptor.length; i++) {
            if (descriptor[i] == (byte) 0x85 && descriptor[i + 1] == LONG_REPORT) {
                return true;
            }
        }
        return false;
    }

    private boolean findMouse(String hidId, boolean receiver) throws IOException, InterruptedException {
        int first = receiver ? 1 : DIRECT_DEVICE;
        int last = receiver ? RECEIVER_SLOTS : DIRECT_DEVICE;
        for (int candidate = first; candidate <= last; candidate++) {
            String key = hidId + "/" + candidate;
            if (WITHOUT_HAPTICS.contains(key)) {
                continue;
            }
            byte[] reply = request(candidate, 0, GET_FEATURE, HAPTIC_FEATURE >> 8, HAPTIC_FEATURE & 0xFF);
            if (reply == null) {
                continue;
            }
            if (reply[4] == 0) {
                WITHOUT_HAPTICS.add(key);
                continue;
            }
            device = candidate;
            hapticIndex = reply[4] & 0xFF;
            return true;
        }
        return false;
    }

    private byte[] request(int target, int feature, int function, int... params)
            throws IOException, InterruptedException {
        byte[] message = message(target, feature, function, params);
        replies.clear();
        output.write(ByteBuffer.wrap(message));
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(REPLY_TIMEOUT_MS);
        byte[] reply;
        while ((reply = replies.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)) != null) {
            if (reply[1] != message[1] && reply[1] != (byte) ~message[1]) {
                continue;
            }
            if (reply[2] == message[2] && reply[3] == message[3]) {
                return reply;
            }
            boolean error = reply[2] == (byte) 0xFF || reply[2] == (byte) 0x8F;
            if (error && reply[3] == message[2] && reply[4] == message[3]) {
                return null;
            }
        }
        return null;
    }

    private static byte[] message(int target, int feature, int function, int... params) {
        byte[] message = new byte[LONG_REPORT_LENGTH];
        message[0] = LONG_REPORT;
        message[1] = (byte) target;
        message[2] = (byte) feature;
        message[3] = (byte) (function << 4 | SOFTWARE_ID);
        for (int i = 0; i < params.length; i++) {
            message[4 + i] = (byte) params[i];
        }
        return message;
    }

    private void readReports() {
        ByteBuffer buffer = ByteBuffer.allocate(64);
        try {
            while (true) {
                buffer.clear();
                int length = input.read(buffer);
                if (length < 0) {
                    break;
                }
                byte id = buffer.get(0);
                if (length >= 7 && (id == LONG_REPORT || id == SHORT_REPORT)) {
                    replies.offer(Arrays.copyOf(buffer.array(), length));
                }
            }
        } catch (IOException ignored) {
        }
        disconnected();
    }

    @Override
    public void trigger(int pattern, int intensity) {
        byte[] message = message(device, hapticIndex, PLAY_WAVEFORM, WAVEFORMS[pattern]);
        executor.execute(() -> {
            try {
                output.write(ByteBuffer.wrap(message));
            } catch (IOException e) {
                disconnected();
            }
        });
    }

    private void disconnected() {
        if (closed.compareAndSet(false, true)) {
            closeChannels();
            onClosed.run();
        }
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            closeChannels();
        }
    }

    private void closeChannels() {
        try (input; output) {
        } catch (IOException ignored) {
        }
    }

    @Override
    public String toString() {
        return "MX Master 4 on " + node;
    }
}
