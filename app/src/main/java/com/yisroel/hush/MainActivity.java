package com.yisroel.hush;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Hush: a home screen that lets you hide apps behind a PIN.
 * Long-press any app to hide it. Long-press the clock to open the hidden vault.
 */
public class MainActivity extends Activity {

    static class App {
        String label;
        ComponentName cn;
        Drawable icon;
        String key() { return cn.flattenToString(); }
    }

    private static final String PREFS = "hush";
    private static final String KEY_PIN = "pin";
    private static final String KEY_HIDDEN = "hidden";
    private static final String KEY_INVISIBLE = "invisible";

    private SharedPreferences prefs;
    private final List<App> all = new ArrayList<>();
    private final List<App> shown = new ArrayList<>();
    private AppAdapter adapter;
    private TextView clock, date;
    private EditText search;
    private GridView grid;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { loadApps(); }
    };
    private final BroadcastReceiver timeReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { updateClock(); }
    };

    // ---------- Setup ----------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        buildUi();

        IntentFilter pf = new IntentFilter();
        pf.addAction(Intent.ACTION_PACKAGE_ADDED);
        pf.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pf.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pf.addDataScheme("package");
        register(pkgReceiver, pf);

        IntentFilter tf = new IntentFilter();
        tf.addAction(Intent.ACTION_TIME_TICK);
        tf.addAction(Intent.ACTION_TIME_CHANGED);
        tf.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        register(timeReceiver, tf);

        loadApps();
        if (!prefs.contains(KEY_PIN)) ui.post(() -> setPinDialog(true));
    }

    private void register(BroadcastReceiver r, IntentFilter f) {
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(r, f);
    }

    @Override
    protected void onDestroy() {
        try { unregisterReceiver(pkgReceiver); } catch (Exception ignored) {}
        try { unregisterReceiver(timeReceiver); } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateClock();
        applyFilter();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Home button pressed while already on Hush: reset to a clean screen
        resetHome();
    }

    @Override
    public void onBackPressed() {
        // A home screen has nowhere to go "back" to
        resetHome();
    }

    private void resetHome() {
        if (search != null) {
            search.setText("");
            search.clearFocus();
            hideKeyboard();
        }
        if (grid != null) grid.smoothScrollToPosition(0);
    }

    // ---------- UI ----------

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private void shadow(TextView t) {
        t.setShadowLayer(6f, 0f, 1f, 0xAA000000);
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setPadding(dp(16), dp(24), dp(16), 0);

        clock = new TextView(this);
        clock.setTextColor(Color.WHITE);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 60);
        clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clock.setGravity(Gravity.CENTER_HORIZONTAL);
        shadow(clock);
        // The secret door: long-press the clock
        clock.setOnLongClickListener(v -> { askPin(this::openVault); return true; });
        root.addView(clock, new LinearLayout.LayoutParams(-1, -2));

        date = new TextView(this);
        date.setTextColor(Color.WHITE);
        date.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        date.setGravity(Gravity.CENTER_HORIZONTAL);
        shadow(date);
        root.addView(date, new LinearLayout.LayoutParams(-1, -2));

        search = new EditText(this);
        search.setHint("Search apps");
        search.setHintTextColor(0xCCFFFFFF);
        search.setTextColor(Color.WHITE);
        search.setSingleLine(true);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        search.setPadding(dp(18), dp(12), dp(18), dp(12));
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(0x55000000);
        pill.setCornerRadius(dp(28));
        search.setBackground(pill);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) { applyFilter(); }
            public void afterTextChanged(Editable s) {}
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.setMargins(dp(8), dp(20), dp(8), dp(16));
        root.addView(search, sp);

        grid = new GridView(this);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(88));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setVerticalSpacing(dp(18));
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        grid.setClipToPadding(false);
        grid.setPadding(0, 0, 0, dp(24));
        adapter = new AppAdapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p, v, pos, id) -> launch(shown.get(pos)));
        grid.setOnItemLongClickListener((p, v, pos, id) -> {
            App a = shown.get(pos);
            // An invisible app's menu would show its name, so it's behind the PIN
            if (invisibleSet().contains(a.key())) askPin(() -> invisibleMenu(a));
            else appMenu(a);
            return true;
        });
        root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(root);
    }

    private void updateClock() {
        if (clock == null) return;
        Date now = new Date();
        clock.setText(DateFormat.getTimeInstance(DateFormat.SHORT).format(now));
        date.setText(new SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(now));
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null && search != null) imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
    }

    class AppAdapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int p) { return shown.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            LinearLayout cell;
            ImageView icon;
            TextView label;
            if (convert == null) {
                cell = new LinearLayout(MainActivity.this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                icon = new ImageView(MainActivity.this);
                cell.addView(icon, new LinearLayout.LayoutParams(dp(54), dp(54)));
                label = new TextView(MainActivity.this);
                label.setTextColor(Color.WHITE);
                label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                label.setGravity(Gravity.CENTER_HORIZONTAL);
                label.setSingleLine(true);
                label.setEllipsize(TextUtils.TruncateAt.END);
                label.setPadding(dp(2), dp(6), dp(2), 0);
                shadow(label);
                cell.addView(label, new LinearLayout.LayoutParams(-1, -2));
                cell.setTag(new Object[]{icon, label});
            } else {
                cell = (LinearLayout) convert;
            }
            Object[] h = (Object[]) cell.getTag();
            icon = (ImageView) h[0];
            label = (TextView) h[1];
            App a = shown.get(pos);
            if (invisibleSet().contains(a.key())) {
                // Keeps its spot, shows nothing
                icon.setImageDrawable(null);
                label.setText(" ");
            } else {
                icon.setImageDrawable(a.icon);
                label.setText(a.label);
            }
            return cell;
        }
    }

    // ---------- Apps ----------

    private void loadApps() {
        new Thread(() -> {
            PackageManager pm = getPackageManager();
            Intent main = new Intent(Intent.ACTION_MAIN);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> infos = pm.queryIntentActivities(main, 0);
            List<App> list = new ArrayList<>();
            for (ResolveInfo ri : infos) {
                if (ri.activityInfo == null) continue;
                if (getPackageName().equals(ri.activityInfo.packageName)) continue;
                App a = new App();
                a.label = String.valueOf(ri.loadLabel(pm));
                a.cn = new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name);
                a.icon = ri.loadIcon(pm);
                list.add(a);
            }
            Collections.sort(list, (x, y) -> x.label.compareToIgnoreCase(y.label));
            ui.post(() -> {
                all.clear();
                all.addAll(list);
                applyFilter();
            });
        }).start();
    }

    private Set<String> hiddenSet() {
        return new HashSet<>(prefs.getStringSet(KEY_HIDDEN, new HashSet<>()));
    }

    private void saveHidden(Set<String> s) {
        prefs.edit().putStringSet(KEY_HIDDEN, s).apply();
    }

    private Set<String> invisibleSet() {
        return new HashSet<>(prefs.getStringSet(KEY_INVISIBLE, new HashSet<>()));
    }

    private void saveInvisible(Set<String> s) {
        prefs.edit().putStringSet(KEY_INVISIBLE, s).apply();
    }

    /** Puts an app back to normal: visible, with its icon and name. */
    private void restore(App a) {
        Set<String> h = hiddenSet();
        h.remove(a.key());
        saveHidden(h);
        Set<String> inv = invisibleSet();
        inv.remove(a.key());
        saveInvisible(inv);
        applyFilter();
    }

    private void applyFilter() {
        if (adapter == null) return;
        Set<String> hidden = hiddenSet();
        Set<String> invisible = invisibleSet();
        String q = search == null ? "" : search.getText().toString().trim().toLowerCase(Locale.getDefault());
        shown.clear();
        for (App a : all) {
            if (hidden.contains(a.key())) continue;
            // Invisible apps never show up in search (a blank result would give them away)
            if (!q.isEmpty() && invisible.contains(a.key())) continue;
            if (!q.isEmpty() && !a.label.toLowerCase(Locale.getDefault()).contains(q)) continue;
            shown.add(a);
        }
        adapter.notifyDataSetChanged();
    }

    private void launch(App a) {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        i.setComponent(a.cn);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Couldn't open " + a.label, Toast.LENGTH_SHORT).show();
        }
        resetHome();
    }

    private void openAppInfo(App a) {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + a.cn.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception ignored) {}
    }

    private void appMenu(App a) {
        new AlertDialog.Builder(this)
                .setTitle(a.label)
                .setItems(new String[]{
                        "Hide this app (remove from screen)",
                        "Make invisible (keeps its spot)",
                        "App info"}, (d, which) -> {
                    if (which == 2) { openAppInfo(a); return; }
                    if (!prefs.contains(KEY_PIN)) { setPinDialog(true); return; }
                    if (which == 0) {
                        Set<String> h = hiddenSet();
                        h.add(a.key());
                        saveHidden(h);
                        applyFilter();
                        Toast.makeText(this, a.label + " is hidden. Long-press the clock to find it.",
                                Toast.LENGTH_LONG).show();
                    } else {
                        Set<String> inv = invisibleSet();
                        inv.add(a.key());
                        saveInvisible(inv);
                        applyFilter();
                        Toast.makeText(this, a.label + " is invisible. Tap its empty spot to open it.",
                                Toast.LENGTH_LONG).show();
                    }
                })
                .show();
    }

    private void invisibleMenu(App a) {
        new AlertDialog.Builder(this)
                .setTitle(a.label + " (invisible)")
                .setItems(new String[]{"Make visible again", "Hide completely", "App info"}, (d, which) -> {
                    if (which == 0) {
                        restore(a);
                        Toast.makeText(this, a.label + " is visible again", Toast.LENGTH_SHORT).show();
                    } else if (which == 1) {
                        restore(a);
                        Set<String> h = hiddenSet();
                        h.add(a.key());
                        saveHidden(h);
                        applyFilter();
                    } else {
                        openAppInfo(a);
                    }
                })
                .show();
    }

    // ---------- PIN ----------

    private static String hash(String pin) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] b = md.digest(("hush:" + pin).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format("%02x", x));
            return sb.toString();
        } catch (Exception e) {
            return pin;
        }
    }

    private EditText pinField(String hint) {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setHint(hint);
        e.setGravity(Gravity.CENTER);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        return e;
    }

    private View padded(View v) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setPadding(dp(24), dp(8), dp(24), 0);
        wrap.addView(v, new LinearLayout.LayoutParams(-1, -2));
        return wrap;
    }

    private void showKeyboard(AlertDialog d) {
        if (d.getWindow() != null)
            d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }

    /** firstTime = welcome screen that can't be skipped. */
    private void setPinDialog(boolean firstTime) {
        EditText field = pinField("New PIN (4+ digits)");
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(firstTime ? "Welcome to Hush" : "Change PIN")
                .setMessage(firstTime
                        ? "Pick a PIN. You'll need it to see your hidden apps.\n\n"
                          + "To hide an app or make it invisible: long-press it.\n"
                          + "To see hidden apps: long-press the clock."
                        : "Enter your new PIN.")
                .setView(padded(field))
                .setCancelable(!firstTime)
                .setPositiveButton("Save PIN", null)
                .create();
        if (!firstTime) d.setButton(AlertDialog.BUTTON_NEGATIVE, "Cancel", (x, y) -> {});
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String pin = field.getText().toString().trim();
            if (pin.length() < 4) {
                Toast.makeText(this, "Use at least 4 digits", Toast.LENGTH_SHORT).show();
                return;
            }
            prefs.edit().putString(KEY_PIN, hash(pin)).apply();
            d.dismiss();
            Toast.makeText(this, "PIN saved", Toast.LENGTH_SHORT).show();
            if (firstTime) askMakeHome();
        }));
        showKeyboard(d);
        d.show();
    }

    private void askPin(Runnable onSuccess) {
        if (!prefs.contains(KEY_PIN)) { setPinDialog(true); return; }
        EditText field = pinField("PIN");
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("Enter PIN")
                .setView(padded(field))
                .setPositiveButton("Open", null)
                .setNegativeButton("Cancel", null)
                .create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String pin = field.getText().toString().trim();
            if (hash(pin).equals(prefs.getString(KEY_PIN, ""))) {
                d.dismiss();
                onSuccess.run();
            } else {
                field.setText("");
                Toast.makeText(this, "Wrong PIN", Toast.LENGTH_SHORT).show();
            }
        }));
        showKeyboard(d);
        d.show();
    }

    // ---------- Hidden vault ----------

    private void openVault() {
        Set<String> hidden = hiddenSet();
        Set<String> invisible = invisibleSet();
        List<App> items = new ArrayList<>();
        for (App a : all) if (hidden.contains(a.key()) || invisible.contains(a.key())) items.add(a);

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("Hidden & invisible apps")
                .setNeutralButton("Settings", (d, w) -> settingsMenu())
                .setNegativeButton("Close", null);

        if (items.isEmpty()) {
            b.setMessage("Nothing hidden yet. Long-press any app on the home screen to hide it.");
        } else {
            String[] labels = new String[items.size()];
            for (int i = 0; i < labels.length; i++) {
                App a = items.get(i);
                labels[i] = invisible.contains(a.key()) ? a.label + "  (invisible)" : a.label;
            }
            b.setItems(labels, (d, which) -> hiddenAppMenu(items.get(which)));
        }
        b.show();
    }

    private void hiddenAppMenu(App a) {
        new AlertDialog.Builder(this)
                .setTitle(a.label)
                .setItems(new String[]{"Open", "Unhide (put back on home screen)"}, (d, which) -> {
                    if (which == 0) {
                        launch(a);
                    } else {
                        restore(a);
                        Toast.makeText(this, a.label + " is back on the home screen", Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private void settingsMenu() {
        new AlertDialog.Builder(this)
                .setTitle("Hush settings")
                .setItems(new String[]{"Change PIN", "Make Hush my home screen", "Unhide all apps"}, (d, which) -> {
                    if (which == 0) setPinDialog(false);
                    else if (which == 1) openHomeSettings();
                    else {
                        saveHidden(new HashSet<>());
                        saveInvisible(new HashSet<>());
                        applyFilter();
                        Toast.makeText(this, "All apps are visible again", Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private void askMakeHome() {
        new AlertDialog.Builder(this)
                .setTitle("Make Hush your home screen?")
                .setMessage("On the next screen, choose Hush as your Home app. Then the Home button always brings you here.")
                .setPositiveButton("Set it up", (d, w) -> openHomeSettings())
                .setNegativeButton("Later", null)
                .show();
    }

    private void openHomeSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
        } catch (Exception e) {
            try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception ignored) {}
        }
    }
}
