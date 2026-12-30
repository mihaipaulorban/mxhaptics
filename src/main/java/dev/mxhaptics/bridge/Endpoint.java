package dev.mxhaptics.bridge;

import dev.mxhaptics.config.ConnectionMode;
import dev.mxhaptics.config.HapticConfig;

record Endpoint(boolean direct, String url, boolean trustAllCertificates) {

    static Endpoint from(HapticConfig config) {
        boolean direct = switch (config.connection) {
            case LINUX -> true;
            case HAPTICWEB -> false;
            case AUTO -> isLinux() && HapticConfig.DEFAULT_URL.equals(config.bridgeUrl);
        };
        return new Endpoint(direct, config.bridgeUrl, config.trustAllCertificates);
    }

    private static boolean isLinux() {
        return System.getProperty("os.name", "").startsWith("Linux");
    }

    long maxBackoffSeconds() {
        return direct ? 5 : 60;
    }
}
