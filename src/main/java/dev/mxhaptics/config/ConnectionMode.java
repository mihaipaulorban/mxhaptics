package dev.mxhaptics.config;

import com.google.gson.annotations.SerializedName;

public enum ConnectionMode {

    @SerializedName("auto")
    AUTO("auto"),

    @SerializedName("hapticweb")
    HAPTICWEB("hapticweb"),

    @SerializedName("linux")
    LINUX("linux");

    private final String key;

    ConnectionMode(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }
}
