package dev.mxhaptics.bridge;

interface HapticConnection {

    void trigger(int pattern, int intensity);

    void close();
}
