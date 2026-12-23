package com.example.lynkwatch.probe;

import java.util.Locale;

public final class FieldClassifier {
    public static final int BATTERY = 1;
    public static final int RANGE = 2;
    public static final int LOCK = 4;
    public static final int CLIMATE = 8;
    public static final int FIELD_COUNT = 4;

    private FieldClassifier() {
    }

    public static int classify(String value) {
        if (value == null || value.isEmpty()) {
            return 0;
        }
        String text = value.toLowerCase(Locale.ROOT);
        int mask = 0;
        if (containsAny(text, "电量", "电池", "battery")) {
            mask |= BATTERY;
        }
        if (containsAny(text, "续航", "公里", "km")) {
            mask |= RANGE;
        }
        if (containsAny(text, "锁车", "车锁", "已锁", "未锁", "lock")) {
            mask |= LOCK;
        }
        if (containsAny(text, "空调", "climate", "冷风", "暖风")) {
            mask |= CLIMATE;
        }
        return mask;
    }

    private static boolean containsAny(String text, String... values) {
        for (String value : values) {
            if (text.contains(value)) {
                return true;
            }
        }
        return false;
    }
}
