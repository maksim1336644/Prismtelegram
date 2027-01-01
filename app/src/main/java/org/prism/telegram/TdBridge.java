package org.prism.telegram;

import org.json.JSONObject;
import java.nio.charset.StandardCharsets;

final class TdBridge {
    static { System.loadLibrary("prism"); }
    static native boolean start();
    private static native void send(byte[] json);
    static native byte[] receive();
    static void send(JSONObject json) {
        send(json.toString().getBytes(StandardCharsets.UTF_8));
    }
}
