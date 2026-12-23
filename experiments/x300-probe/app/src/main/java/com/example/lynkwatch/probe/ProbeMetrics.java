package com.example.lynkwatch.probe;

public final class ProbeMetrics {
    public long durationMs;
    public long screenOffMs;
    public int screenOffTransitions;
    public int heartbeatsOn;
    public int heartbeatsOff;
    public int heartbeatsLocked;

    public int widgetUpdatesOn;
    public int widgetUpdatesOff;
    public int widgetUpdatesLocked;
    public int widgetScansReadableOn;
    public int widgetScansReadableOff;
    public int widgetScansReadableLocked;
    public final int[] widgetFieldHitsOff = new int[FieldClassifier.FIELD_COUNT];
    public final int[] widgetFieldHitsLocked = new int[FieldClassifier.FIELD_COUNT];

    public int accessibilityEventsOn;
    public int accessibilityEventsOff;
    public int accessibilityEventsLocked;
    public int accessibilitySamplesOn;
    public int accessibilitySamplesOff;
    public int accessibilitySamplesLocked;
    public int accessibilityReadableOn;
    public int accessibilityReadableOff;
    public int accessibilityReadableLocked;
    public final int[] accessibilityFieldHitsOff = new int[FieldClassifier.FIELD_COUNT];
    public final int[] accessibilityFieldHitsLocked = new int[FieldClassifier.FIELD_COUNT];

    public void addWidgetFieldHits(int mask, boolean screenOn, boolean keyguardLocked) {
        if (!screenOn) {
            addFieldHits(widgetFieldHitsOff, mask);
        }
        if (keyguardLocked) {
            addFieldHits(widgetFieldHitsLocked, mask);
        }
    }

    public void addAccessibilityFieldHits(int mask, boolean screenOn, boolean keyguardLocked) {
        if (!screenOn) {
            addFieldHits(accessibilityFieldHitsOff, mask);
        }
        if (keyguardLocked) {
            addFieldHits(accessibilityFieldHitsLocked, mask);
        }
    }

    private static void addFieldHits(int[] counts, int mask) {
        int[] flags = {
                FieldClassifier.BATTERY,
                FieldClassifier.RANGE,
                FieldClassifier.LOCK,
                FieldClassifier.CLIMATE
        };
        for (int index = 0; index < flags.length; index++) {
            if ((mask & flags[index]) != 0) {
                counts[index]++;
            }
        }
    }
}
