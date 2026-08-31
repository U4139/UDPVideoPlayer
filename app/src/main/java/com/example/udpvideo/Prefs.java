package com.example.udpvideo;

import android.content.SharedPreferences;

/** 设置项的持久化工具类。 */
public final class Prefs {

    public static final String NAME = "udp_player";

    public static final String KEY_REMOTE_IP = "remote_ip";
    public static final String KEY_REMOTE_PORT = "remote_port";
    public static final String KEY_LISTEN_PORT = "listen_port";
    public static final String KEY_VIDEO_ROOT = "video_root";
    public static final String KEY_DEBUG_VISIBLE = "debug_visible";

    public static final String DEFAULT_REMOTE_IP = "192.168.1.100";
    public static final int DEFAULT_REMOTE_PORT = 9000;
    public static final int DEFAULT_LISTEN_PORT = 8888;
    public static final String DEFAULT_VIDEO_ROOT = "/sdcard/UdpVideo";
    public static final boolean DEFAULT_DEBUG_VISIBLE = false;

    private Prefs() {
    }

    public static String getString(SharedPreferences sp, String key, String def) {
        return sp.getString(key, def);
    }

    public static int getInt(SharedPreferences sp, String key, int def) {
        return sp.getInt(key, def);
    }

    public static void putString(SharedPreferences sp, String key, String value) {
        sp.edit().putString(key, value).apply();
    }

    public static void putInt(SharedPreferences sp, String key, int value) {
        sp.edit().putInt(key, value).apply();
    }

    public static boolean getBoolean(SharedPreferences sp, String key, boolean def) {
        return sp.getBoolean(key, def);
    }

    public static void putBoolean(SharedPreferences sp, String key, boolean value) {
        sp.edit().putBoolean(key, value).apply();
    }
}
