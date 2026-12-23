package com.example.lynkwatch.probe;

import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;

public final class ProbeWidgetHost extends AppWidgetHost {
    public ProbeWidgetHost(Context context, int hostId) {
        super(context, hostId);
    }

    @Override
    protected AppWidgetHostView onCreateView(
            Context context,
            int appWidgetId,
            AppWidgetProviderInfo appWidget
    ) {
        ProbeWidgetHostView view = new ProbeWidgetHostView(context);
        view.setProbeWidgetId(appWidgetId);
        return view;
    }
}
