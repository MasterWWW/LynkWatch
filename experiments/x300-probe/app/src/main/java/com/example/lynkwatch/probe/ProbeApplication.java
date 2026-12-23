package com.example.lynkwatch.probe;

import android.app.Application;

public final class ProbeApplication extends Application {
    private static final int HOST_ID = 0x4c57;
    private ProbeWidgetHost widgetHost;

    @Override
    public void onCreate() {
        super.onCreate();
        ProbeRecorder.initialize(this);
        widgetHost = new ProbeWidgetHost(this, HOST_ID);
        widgetHost.startListening();
    }

    public ProbeWidgetHost getWidgetHost() {
        return widgetHost;
    }
}
