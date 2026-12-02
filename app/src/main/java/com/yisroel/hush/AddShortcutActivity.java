package com.yisroel.hush;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.LauncherApps;
import android.content.pm.ShortcutInfo;
import android.os.Bundle;
import android.os.UserManager;

import java.util.HashSet;
import java.util.Set;

/**
 * Shows "Add to Home screen?" when an app like Chrome wants to put a shortcut
 * (for example a website) on Hush.
 */
public class AddShortcutActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LauncherApps la = (LauncherApps) getSystemService(Context.LAUNCHER_APPS_SERVICE);
        LauncherApps.PinItemRequest req;
        try {
            req = la.getPinItemRequest(getIntent());
        } catch (Exception e) {
            finish();
            return;
        }
        if (req == null || !req.isValid()
                || req.getRequestType() != LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) {
            finish();
            return;
        }
        ShortcutInfo si = req.getShortcutInfo();
        CharSequence name = si.getShortLabel() != null ? si.getShortLabel() : si.getLongLabel();
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Add to Home screen?")
                .setMessage(name == null ? "" : name)
                .setPositiveButton("Add", (d, w) -> {
                    try {
                        if (req.accept()) {
                            UserManager um = (UserManager) getSystemService(Context.USER_SERVICE);
                            String key = "s:" + si.getPackage() + "/" + si.getId() + "#"
                                    + um.getSerialNumberForUser(si.getUserHandle());
                            SharedPreferences prefs = getSharedPreferences("hush", MODE_PRIVATE);
                            Set<String> pend = new HashSet<>(prefs.getStringSet("pendingShortcuts", new HashSet<>()));
                            pend.add(key);
                            prefs.edit().putStringSet("pendingShortcuts", pend).apply();
                        }
                    } catch (Exception ignored) {}
                    finish();
                })
                .setNegativeButton("Cancel", (d, w) -> finish())
                .setOnCancelListener(d -> finish())
                .show();
    }
}
