package com.example.lynkwatch.probe;

import android.appwidget.AppWidgetHostView;
import android.content.Context;
import android.widget.RemoteViews;

public final class ProbeWidgetHostView extends AppWidgetHostView {
    private int widgetId = -1;

    public ProbeWidgetHostView(Context context) {
        super(context);
    }

    public void setProbeWidgetId(int widgetId) {
        this.widgetId = widgetId;
    }

    @Override
    public void updateAppWidget(RemoteViews views) {
        super.updateAppWidget(views);
        postDelayed(this::observeTree, 250L);
    }

    private void observeTree() {
        WidgetTreeScanner.Result result = WidgetTreeScanner.scan(this);
        ProbeRecorder.get().onWidgetUpdate(widgetId, result.readable, result.mask);
    }
}
