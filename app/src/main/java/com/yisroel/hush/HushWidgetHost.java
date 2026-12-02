package com.yisroel.hush;

import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;

/** Hosts live widgets (weather, Google search bar, etc.) on the Hush home screen. */
public class HushWidgetHost extends AppWidgetHost {
    public HushWidgetHost(Context c, int id) {
        super(c, id);
    }

    @Override
    protected AppWidgetHostView onCreateView(Context c, int id, AppWidgetProviderInfo info) {
        return new HushWidgetView(c);
    }
}
