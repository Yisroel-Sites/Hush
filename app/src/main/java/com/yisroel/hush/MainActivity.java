package com.yisroel.hush;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ShortcutInfo;
import android.graphics.Rect;
import android.os.UserHandle;
import android.os.UserManager;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.Menu;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Hush: a One UI-style home screen that can hide apps (gone) or make them
 * invisible (keep their spot, show nothing). Hidden apps live behind a PIN.
 */
public class MainActivity extends Activity {

    // ---------- Data ----------

    static class App {
        String label;
        ComponentName cn;
        Drawable icon;
        UserHandle user;
        boolean main = true;      // the normal (personal) profile
        boolean personal = true;  // shows on the Personal tab (main + Samsung dual apps)
        boolean isShortcut;       // a website/app shortcut, e.g. from Chrome
        String pkg, shortcutId;
        String key;
        String key() { return key; }
    }

    static class DragInfo {
        Item item;        // when moving something already on Home
        String key;       // when dragging an app from Apps or from a folder
        boolean fromDrawer;
        Item fromFolder;
        View source;
    }

    private static final String PREFS = "hush";
    private static final String KEY_PIN = "pin";
    private static final String KEY_HIDDEN = "hidden";
    private static final String KEY_INVISIBLE = "invisible";

    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<String, App> apps = new HashMap<>();
    private final List<App> sorted = new ArrayList<>();
    private boolean loaded, pinPrompted, inFront;

    private final List<Item> items = new ArrayList<>();
    /** Custom Apps-screen order copied from Samsung. Empty = A to Z. */
    private final List<Item> drawerItems = new ArrayList<>();
    private int cols, rows, pages, dockCols, homePage, drawerCols, drawerRows;
    private static final String LAYOUT_URL =
            "https://raw.githubusercontent.com/Yisroel-Sites/Hush/main/layout.json";
    private boolean tablet;
    private int iconPx, slop;

    // ---------- Views ----------

    private FrameLayout root;
    private LinearLayout homeLayer, homeDots, editBar;
    private PagedView homePager;
    private CellGrid dock;
    private boolean editMode;

    private FrameLayout drawerLayer;
    private LinearLayout drawerContent, drawerDots;
    private EditText drawerSearch;
    private PagedView drawerPager;
    private CellGrid searchGrid;
    private boolean drawerOpen;

    private FrameLayout folderLayer;
    private Item openFolder;
    private EditText folderTitle;

    private DragInfo dragging;
    private Runnable flip;

    // Apps across profiles, shortcuts, widgets
    private LauncherApps la;
    private UserManager um;
    private final List<App> shortcuts = new ArrayList<>();
    private boolean shortcutsLoaded, hasWork;
    private int tab; // 0 = Personal, 1 = Work
    private LinearLayout tabRow;
    private TextView tabPersonal, tabWork;

    private static final int HOST_ID = 1024, REQ_BIND = 11, REQ_CONFIG = 12;
    private HushWidgetHost host;
    private AppWidgetManager awm;
    private int pendingWidgetId = -1;
    private AppWidgetProviderInfo pendingInfo;
    private PopupMenu widgetPopup;

    private final Runnable reload = this::loadAppsNow;

    private final LauncherApps.Callback laCallback = new LauncherApps.Callback() {
        @Override public void onPackageRemoved(String p, UserHandle u) { loadApps(); }
        @Override public void onPackageAdded(String p, UserHandle u) { loadApps(); }
        @Override public void onPackageChanged(String p, UserHandle u) { loadApps(); }
        @Override public void onPackagesAvailable(String[] p, UserHandle u, boolean r) { loadApps(); }
        @Override public void onPackagesUnavailable(String[] p, UserHandle u, boolean r) { loadApps(); }
        @Override public void onShortcutsChanged(String p, List<ShortcutInfo> s, UserHandle u) { loadApps(); }
    };

    // =====================================================================
    // Lifecycle
    // =====================================================================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        tablet = getResources().getConfiguration().smallestScreenWidthDp >= 600;
        iconPx = dp(tablet ? 60 : 54);
        slop = ViewConfiguration.get(this).getScaledTouchSlop();

        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);

        la = (LauncherApps) getSystemService(Context.LAUNCHER_APPS_SERVICE);
        um = (UserManager) getSystemService(Context.USER_SERVICE);
        awm = AppWidgetManager.getInstance(this);
        host = new HushWidgetHost(getApplicationContext(), HOST_ID);

        loadLayout();
        buildUi();

        try { la.registerCallback(laCallback, ui); } catch (Exception ignored) {}
        loadAppsNow();
    }

    @Override
    protected void onStart() {
        super.onStart();
        try { host.startListening(); } catch (Exception ignored) {}
    }

    @Override
    protected void onStop() {
        super.onStop();
        try { host.stopListening(); } catch (Exception ignored) {}
    }

    @Override
    protected void onDestroy() {
        try { la.unregisterCallback(laCallback); } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        inFront = true;
        // A shortcut was just added from another app (e.g. Chrome)
        if (!getSet("pendingShortcuts").isEmpty() || (!shortcutsLoaded && loaded)) loadApps();
    }

    @Override
    protected void onPause() {
        super.onPause();
        inFront = false;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        boolean wasHome = inFront;
        if (openFolder != null) closeFolder();
        else if (drawerOpen) closeDrawer(wasHome);
        else if (editMode) exitEditMode();
        else if (wasHome) homePager.setPage(homePage, true);
    }

    @Override
    public void onBackPressed() {
        if (openFolder != null) closeFolder();
        else if (drawerOpen) closeDrawer(true);
        else if (editMode) exitEditMode();
    }

    // =====================================================================
    // Small helpers
    // =====================================================================

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private Drawable copy(Drawable d) {
        if (d == null) return null;
        Drawable.ConstantState cs = d.getConstantState();
        return cs != null ? cs.newDrawable(getResources()).mutate() : d;
    }

    private GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(root.getWindowToken(), 0);
    }

    private Set<String> getSet(String k) {
        return new HashSet<>(prefs.getStringSet(k, new HashSet<>()));
    }

    private void putSet(String k, Set<String> s) {
        prefs.edit().putStringSet(k, s).apply();
    }

    private boolean isHidden(String key) { return getSet(KEY_HIDDEN).contains(key); }
    private boolean isInvisible(String key) { return getSet(KEY_INVISIBLE).contains(key); }

    // =====================================================================
    // Layout storage
    // =====================================================================

    private void loadLayout() {
        cols = prefs.getInt("cols", tablet ? 6 : 4);
        rows = prefs.getInt("rows", tablet ? 5 : 6);
        pages = Math.max(1, prefs.getInt("pages", 1));
        dockCols = prefs.getInt("dockCols", cols);
        homePage = prefs.getInt("homePage", 0);
        drawerCols = prefs.getInt("drawerCols", cols);
        drawerRows = prefs.getInt("drawerRows", rows);
        items.clear();
        drawerItems.clear();
        try {
            String d = prefs.getString("drawerLayout", null);
            if (d != null) {
                JSONArray a = new JSONArray(d);
                for (int i = 0; i < a.length(); i++) drawerItems.add(Item.fromJson(a.getJSONObject(i)));
            }
        } catch (Exception ignored) {}
        String s = prefs.getString("layout", null);
        if (s == null) return;
        try {
            JSONArray a = new JSONArray(s);
            for (int i = 0; i < a.length(); i++) items.add(Item.fromJson(a.getJSONObject(i)));
        } catch (Exception ignored) {}
    }

    private void saveLayout() {
        JSONArray a = new JSONArray();
        JSONArray d = new JSONArray();
        try {
            for (Item it : items) a.put(it.toJson());
            for (Item it : drawerItems) d.put(it.toJson());
        } catch (Exception ignored) {}
        prefs.edit()
                .putString("layout", a.toString())
                .putString("drawerLayout", d.toString())
                .putInt("pages", pages)
                .putInt("cols", cols)
                .putInt("rows", rows)
                .putInt("dockCols", dockCols)
                .putInt("homePage", homePage)
                .putInt("drawerCols", drawerCols)
                .putInt("drawerRows", drawerRows)
                .apply();
    }

    /** The app or folder sitting exactly in this cell (not widgets). */
    private Item itemAt(int page, int row, int col) {
        for (Item it : items)
            if (!it.isWidget() && it.page == page && it.row == row && it.col == col) return it;
        return null;
    }

    /** Whatever covers this cell, including a widget that spans over it. */
    private Item occupant(int page, int row, int col) {
        for (Item it : items) {
            if (it.page != page) continue;
            if (it.isWidget()) {
                if (row >= it.row && row < it.row + it.spanY && col >= it.col && col < it.col + it.spanX) return it;
            } else if (it.row == row && it.col == col) return it;
        }
        return null;
    }

    private boolean rectFree(int page, int row, int col, int sx, int sy, Item ignore) {
        if (row < 0 || col < 0 || row + sy > rows || col + sx > cols) return false;
        for (int r = row; r < row + sy; r++)
            for (int c = col; c < col + sx; c++) {
                Item o = occupant(page, r, c);
                if (o != null && o != ignore) return false;
            }
        return true;
    }

    private int[] firstEmpty() {
        for (int p = 0; p < pages; p++)
            for (int r = 0; r < rows; r++)
                for (int c = 0; c < cols; c++)
                    if (occupant(p, r, c) == null) return new int[]{p, r, c};
        pages++;
        return new int[]{pages - 1, 0, 0};
    }

    /** Finds room for a widget, starting on the page you're looking at. */
    private int[] findSpace(int sx, int sy, int startPage) {
        for (int k = 0; k < pages; k++) {
            int p = (startPage + k) % pages;
            for (int r = 0; r + sy <= rows; r++)
                for (int c = 0; c + sx <= cols; c++)
                    if (rectFree(p, r, c, sx, sy, null)) return new int[]{p, r, c};
        }
        pages++;
        return new int[]{pages - 1, 0, 0};
    }

    /** Drops uninstalled/hidden apps and tidies folders (1 app = no folder). */
    private void normalize() {
        normalize(items);
        normalize(drawerItems);
    }

    private void normalize(List<Item> items) {
        Set<String> hidden = getSet(KEY_HIDDEN);
        for (Item it : new ArrayList<>(items)) {
            if (it.folder) {
                List<String> keep = new ArrayList<>();
                for (String k : it.apps) {
                    if (hidden.contains(k)) continue;
                    boolean sc = k.startsWith("s:") && !shortcutsLoaded;
                    if (loaded && !sc && !apps.containsKey(k)) continue;
                    if (!keep.contains(k)) keep.add(k);
                }
                it.apps = keep;
                if (keep.isEmpty()) items.remove(it);
                else if (keep.size() == 1) {
                    it.folder = false;
                    it.key = keep.get(0);
                    it.apps = new ArrayList<>();
                }
            } else if (it.isWidget()) {
                if (loaded && awm.getAppWidgetInfo(it.widgetId) == null) {
                    try { host.deleteAppWidgetId(it.widgetId); } catch (Exception ignored) {}
                    items.remove(it);
                }
            } else {
                // Shortcuts can only be read while Hush is the home app; keep them until then
                if (it.key != null && it.key.startsWith("s:") && !shortcutsLoaded) continue;
                if (hidden.contains(it.key) || (loaded && !apps.containsKey(it.key))) items.remove(it);
            }
        }
    }

    // =====================================================================
    // Apps
    // =====================================================================

    /** Reloads apps soon (several changes in a row only reload once). */
    private void loadApps() {
        ui.removeCallbacks(reload);
        ui.postDelayed(reload, 300);
    }

    private String serialSuffix(UserHandle u, boolean main) {
        return main ? "" : "#" + um.getSerialNumberForUser(u);
    }

    private void loadAppsNow() {
        new Thread(() -> {
            UserHandle me = android.os.Process.myUserHandle();
            float density = getResources().getDisplayMetrics().density;
            List<App> list = new ArrayList<>();
            List<App> scs = new ArrayList<>();
            boolean work = false, scOk = false;
            List<UserHandle> users;
            try { users = um.getUserProfiles(); } catch (Exception e) { users = new ArrayList<>(); users.add(me); }
            for (UserHandle u : users) {
                boolean main = u.equals(me);
                // Samsung puts Dual Messenger apps (like a 2nd WhatsApp) in profile 95-99
                int uid = u.hashCode();
                boolean personal = main || (uid >= 95 && uid <= 99);
                List<LauncherActivityInfo> acts;
                try { acts = la.getActivityList(null, u); } catch (Exception e) { continue; }
                for (LauncherActivityInfo ai : acts) {
                    if (main && getPackageName().equals(ai.getComponentName().getPackageName())) continue;
                    App a = new App();
                    a.label = String.valueOf(ai.getLabel());
                    a.cn = ai.getComponentName();
                    a.pkg = a.cn.getPackageName();
                    a.user = u;
                    a.main = main;
                    a.personal = personal;
                    try { a.icon = main ? ai.getIcon(0) : ai.getBadgedIcon(0); } catch (Exception e) { a.icon = null; }
                    a.key = a.cn.flattenToString() + serialSuffix(u, main);
                    if (!personal) work = true;
                    list.add(a);
                }
                // Shortcuts pinned to Hush (only works while Hush is the home app)
                try {
                    if (la.hasShortcutHostPermission()) {
                        LauncherApps.ShortcutQuery q = new LauncherApps.ShortcutQuery();
                        q.setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED);
                        List<ShortcutInfo> pinned = la.getShortcuts(q, u);
                        if (pinned != null) for (ShortcutInfo si : pinned) {
                            App a = new App();
                            a.isShortcut = true;
                            a.pkg = si.getPackage();
                            a.shortcutId = si.getId();
                            a.user = u;
                            a.main = main;
                            a.personal = personal;
                            a.cn = si.getActivity();
                            CharSequence l = si.getShortLabel();
                            if (l == null) l = si.getLongLabel();
                            a.label = l == null ? "" : l.toString();
                            try { a.icon = la.getShortcutBadgedIconDrawable(si, (int) (density * 160)); } catch (Exception e) { a.icon = null; }
                            a.key = "s:" + a.pkg + "/" + a.shortcutId + "#" + um.getSerialNumberForUser(u);
                            scs.add(a);
                        }
                        scOk = true;
                    }
                } catch (Exception ignored) {}
            }
            // A to Z, and your normal apps before their Work/Dual copies
            Collections.sort(list, (x, y) -> {
                int c = x.label.compareToIgnoreCase(y.label);
                if (c != 0) return c;
                return Boolean.compare(!x.main, !y.main);
            });
            final boolean fWork = work, fScOk = scOk;
            ui.post(() -> {
                apps.clear();
                sorted.clear();
                shortcuts.clear();
                for (App a : list) apps.put(a.key(), a);
                for (App a : scs) apps.put(a.key(), a);
                sorted.addAll(list);
                shortcuts.addAll(scs);
                hasWork = fWork;
                shortcutsLoaded = fScOk;
                loaded = true;
                if (!prefs.contains("layout")) seedLayout();
                placePendingShortcuts();
                normalize();
                saveLayout();
                renderAll();
                if (!prefs.contains(KEY_PIN) && !pinPrompted) {
                    pinPrompted = true;
                    setPinDialog(true);
                }
            });
        }).start();
    }

    private String pkgFor(Intent i) {
        try {
            ResolveInfo ri = getPackageManager().resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null && !"android".equals(ri.activityInfo.packageName))
                return ri.activityInfo.packageName;
        } catch (Exception ignored) {}
        return null;
    }

    private String keyForPkg(String pkg) {
        if (pkg == null) return null;
        for (App a : sorted) if (a.main && a.cn.getPackageName().equals(pkg)) return a.key();
        return null;
    }

    /** Shortcuts added from other apps (Chrome "Add to home screen") go to the first free spot. */
    private void placePendingShortcuts() {
        Set<String> pend = getSet("pendingShortcuts");
        if (pend.isEmpty() || !shortcutsLoaded) return;
        Set<String> left = new HashSet<>();
        for (String k : pend) {
            if (!apps.containsKey(k)) { left.add(k); continue; }
            boolean already = false;
            for (Item it : items) if (k.equals(it.key) || it.apps.contains(k)) { already = true; break; }
            if (already) continue;
            int[] pos = firstEmpty();
            items.add(Item.app(k, pos[0], pos[1], pos[2]));
            toast(apps.get(k).label + " added to Home");
        }
        putSet("pendingShortcuts", left);
    }

    /** First-run layout, like a fresh Samsung: dock basics + a Google folder. */
    private void seedLayout() {
        items.clear();
        pages = 1;
        List<String> dockKeys = new ArrayList<>();
        Intent[] roles = {
                new Intent(Intent.ACTION_DIAL),
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING),
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER),
                new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY)
        };
        for (Intent r : roles) {
            String k = keyForPkg(pkgFor(r));
            if (k != null && !dockKeys.contains(k) && dockKeys.size() < cols) dockKeys.add(k);
        }
        for (int i = 0; i < dockKeys.size(); i++) items.add(Item.app(dockKeys.get(i), Item.DOCK, 0, i));

        List<String> google = new ArrayList<>();
        for (App a : sorted) {
            String p = a.cn.getPackageName();
            if ((p.startsWith("com.google.android.") || p.equals("com.android.chrome"))
                    && !dockKeys.contains(a.key()) && google.size() < 16) google.add(a.key());
        }
        int c = 0;
        if (google.size() >= 2) items.add(Item.folder("Google", google, 0, 0, c++));
        for (String p : new String[]{"com.android.vending", "com.sec.android.app.samsungapps", "com.android.settings"}) {
            String k = keyForPkg(p);
            if (k != null && !dockKeys.contains(k) && c < cols) items.add(Item.app(k, 0, 0, c++));
        }
    }

    private void launch(App a, View from) {
        Bundle opts = null;
        Rect bounds = null;
        try {
            if (from != null && from.getWidth() > 0) {
                opts = ActivityOptions.makeClipRevealAnimation(from, 0, 0, from.getWidth(), from.getHeight()).toBundle();
                int[] loc = new int[2];
                from.getLocationOnScreen(loc);
                bounds = new Rect(loc[0], loc[1], loc[0] + from.getWidth(), loc[1] + from.getHeight());
            }
        } catch (Exception ignored) {}
        try {
            if (a.isShortcut) la.startShortcut(a.pkg, a.shortcutId, bounds, opts, a.user);
            else la.startMainActivity(a.cn, a.user, bounds, opts);
        } catch (Exception e) {
            // Fallback for the normal profile
            try {
                Intent i = new Intent(Intent.ACTION_MAIN);
                i.addCategory(Intent.CATEGORY_LAUNCHER);
                i.setComponent(a.cn);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                startActivity(i, opts);
            } catch (Exception e2) {
                toast("Couldn't open " + a.label);
            }
        }
    }

    private void appInfo(App a) {
        try {
            if (a.cn != null && a.user != null) {
                la.startAppDetailsActivity(a.cn, a.user, null, null);
                return;
            }
        } catch (Exception ignored) {}
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception ignored) {}
    }

    private void expandNotifications() {
        try {
            Object sb = getSystemService("statusbar");
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(sb);
        } catch (Exception ignored) {}
    }

    private void openWallpaper() {
        try {
            startActivity(Intent.createChooser(new Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper"));
        } catch (Exception e) {
            toast("Couldn't open wallpaper settings");
        }
    }

    private void openHomeSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
        } catch (Exception e) {
            try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception ignored) {}
        }
    }

    // =====================================================================
    // UI building
    // =====================================================================

    private void buildUi() {
        root = new FrameLayout(this);

        // ----- Home -----
        homeLayer = new LinearLayout(this);
        homeLayer.setOrientation(LinearLayout.VERTICAL);

        homePager = new PagedView(this);
        homePager.setListener(new PagedView.Listener() {
            @Override public void onPageChanged(int p) { updateDots(homeDots, p, homePager.getChildCount()); }
            @Override public void onSwipeUp() { if (!editMode) openDrawer(); }
            @Override public void onSwipeDown() { if (!editMode) expandNotifications(); }
        });
        homeLayer.addView(homePager, new LinearLayout.LayoutParams(-1, 0, 1f));

        homeDots = new LinearLayout(this);
        homeDots.setGravity(Gravity.CENTER);
        homeLayer.addView(homeDots, new LinearLayout.LayoutParams(-1, dp(22)));

        dock = new CellGrid(this, cols, 1);
        homeLayer.addView(dock, new LinearLayout.LayoutParams(-1, iconPx + dp(28)));

        root.addView(homeLayer, new FrameLayout.LayoutParams(-1, -1));

        // ----- Edit bar (long-press empty space) -----
        editBar = new LinearLayout(this);
        editBar.setOrientation(LinearLayout.HORIZONTAL);
        editBar.setBackground(rounded(0xE61C1C1E, 28));
        editBar.setPadding(dp(8), dp(4), dp(8), dp(4));
        editBar.addView(editButton("Wallpapers", this::openWallpaper));
        editBar.addView(editButton("Add page", this::addPage));
        editBar.addView(editButton("Delete page", this::deletePage));
        editBar.addView(editButton("Widgets", this::widgetPicker));
        editBar.addView(editButton("Settings", this::settingsMenu));
        editBar.setVisibility(View.GONE);
        root.addView(editBar, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));

        // ----- Apps screen (swipe up) -----
        drawerLayer = new FrameLayout(this);
        drawerLayer.setBackgroundColor(0xE6141418);
        drawerLayer.setClickable(true);
        drawerContent = new LinearLayout(this);
        drawerContent.setOrientation(LinearLayout.VERTICAL);

        drawerSearch = new EditText(this);
        drawerSearch.setHint("Search");
        drawerSearch.setHintTextColor(0xB3FFFFFF);
        drawerSearch.setTextColor(Color.WHITE);
        drawerSearch.setSingleLine(true);
        drawerSearch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        drawerSearch.setPadding(dp(22), dp(12), dp(22), dp(12));
        drawerSearch.setBackground(rounded(0x33FFFFFF, 26));
        drawerSearch.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) { renderSearch(); }
            public void afterTextChanged(Editable s) {}
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.setMargins(dp(tablet ? 120 : 16), dp(8), dp(tablet ? 120 : 16), dp(20));
        drawerContent.addView(drawerSearch, sp);

        drawerPager = new PagedView(this);
        drawerPager.setListener(new PagedView.Listener() {
            @Override public void onPageChanged(int p) { updateDots(drawerDots, p, drawerPager.getChildCount()); }
            @Override public void onSwipeUp() {}
            @Override public void onSwipeDown() { closeDrawer(true); }
        });
        drawerContent.addView(drawerPager, new LinearLayout.LayoutParams(-1, 0, 1f));

        searchGrid = new CellGrid(this, cols, rows);
        searchGrid.setVisibility(View.GONE);
        drawerContent.addView(searchGrid, new LinearLayout.LayoutParams(-1, 0, 1f));

        drawerDots = new LinearLayout(this);
        drawerDots.setGravity(Gravity.CENTER);
        drawerContent.addView(drawerDots, new LinearLayout.LayoutParams(-1, dp(28)));

        // Personal / Work tabs (only shown if you have Work apps), like Samsung
        tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabPersonal = tabLabel("Personal", 0);
        tabWork = tabLabel("Work", 1);
        tabRow.addView(tabPersonal, new LinearLayout.LayoutParams(0, -2, 1f));
        tabRow.addView(tabWork, new LinearLayout.LayoutParams(0, -2, 1f));
        tabRow.setVisibility(View.GONE);
        drawerContent.addView(tabRow, new LinearLayout.LayoutParams(-1, -2));

        drawerLayer.addView(drawerContent, new FrameLayout.LayoutParams(-1, -1));
        drawerLayer.setVisibility(View.GONE);
        root.addView(drawerLayer, new FrameLayout.LayoutParams(-1, -1));

        // ----- Open folder overlay -----
        folderLayer = new FrameLayout(this);
        folderLayer.setBackgroundColor(0x66000000);
        folderLayer.setOnClickListener(v -> closeFolder());
        folderLayer.setVisibility(View.GONE);
        root.addView(folderLayer, new FrameLayout.LayoutParams(-1, -1));

        // Keep content clear of the status bar and navigation bar
        root.setOnApplyWindowInsetsListener((v, in) -> {
            int l = in.getSystemWindowInsetLeft(), t = in.getSystemWindowInsetTop();
            int r = in.getSystemWindowInsetRight(), b = in.getSystemWindowInsetBottom();
            homeLayer.setPadding(l + dp(10), t + dp(10), r + dp(10), b + dp(6));
            drawerContent.setPadding(l + dp(10), t + dp(16), r + dp(10), b + dp(8));
            FrameLayout.LayoutParams ep = (FrameLayout.LayoutParams) editBar.getLayoutParams();
            ep.bottomMargin = b + dp(28);
            editBar.setLayoutParams(ep);
            return in.consumeSystemWindowInsets();
        });

        setContentView(root);
    }

    private TextView editButton(String text, Runnable action) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setPadding(dp(16), dp(12), dp(16), dp(12));
        t.setOnClickListener(v -> action.run());
        return t;
    }

    private void updateDots(LinearLayout row, int current, int count) {
        if (row == null) return;
        row.removeAllViews();
        if (count <= 1) return;
        for (int i = 0; i < count; i++) {
            View d = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(i == current ? Color.WHITE : 0x80FFFFFF);
            d.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(7), dp(7));
            lp.setMargins(dp(4), 0, dp(4), 0);
            row.addView(d, lp);
        }
    }

    private TextView label(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, tablet ? 13 : 12);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setMaxWidth(dp(tablet ? 104 : 84));
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(dp(2), dp(6), dp(2), 0);
        t.setShadowLayer(8f, 0f, 2f, 0xCC000000);
        return t;
    }

    /** Icon + name. Invisible apps get an empty spot of the same size. */
    private LinearLayout iconView(Drawable icon, String text, boolean invisible, boolean showLabel) {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER_HORIZONTAL);
        v.setPadding(dp(4), dp(4), dp(4), dp(4));
        ImageView iv = new ImageView(this);
        if (!invisible) iv.setImageDrawable(icon);
        v.addView(iv, new LinearLayout.LayoutParams(iconPx, iconPx));
        if (showLabel) v.addView(label(invisible ? " " : text), new LinearLayout.LayoutParams(-2, -2));
        return v;
    }

    private Drawable folderIcon(Item f) {
        Bitmap bm = Bitmap.createBitmap(iconPx, iconPx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0x66FFFFFF);
        c.drawRoundRect(new RectF(0, 0, iconPx, iconPx), iconPx * 0.32f, iconPx * 0.32f, p);
        Set<String> inv = getSet(KEY_INVISIBLE);
        float pad = iconPx * 0.15f, gap = iconPx * 0.07f, s = (iconPx - 2 * pad - gap) / 2f;
        int n = 0;
        for (String k : f.apps) {
            if (n >= 4) break;
            App a = apps.get(k);
            if (a == null || inv.contains(k)) continue;
            float left = pad + (n % 2) * (s + gap), top = pad + (n / 2) * (s + gap);
            Drawable d = copy(a.icon);
            if (d == null) continue;
            d.setBounds((int) left, (int) top, (int) (left + s), (int) (top + s));
            d.draw(c);
            n++;
        }
        return new BitmapDrawable(getResources(), bm);
    }

    private FrameLayout.LayoutParams centered() {
        return new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
    }

    // =====================================================================
    // Rendering
    // =====================================================================

    private void renderAll() {
        renderHome();
        renderDrawer();
    }

    private void renderHome() {
        int keep = homePager.getPage();
        homePager.removeAllViews();
        for (int p = 0; p < pages; p++) {
            PageLayout page = new PageLayout(this, cols, rows);
            CellGrid g = new CellGrid(this, cols, rows);
            for (int r = 0; r < rows; r++)
                for (int c = 0; c < cols; c++)
                    g.addView(makeSlot(p, r, c));
            page.addView(g);
            for (Item it : items) {
                if (!it.isWidget() || it.page != p) continue;
                View wv = widgetView(it);
                if (wv == null) continue;
                wv.setTag(new int[]{it.row, it.col, it.spanX, it.spanY});
                page.addView(wv);
            }
            homePager.addView(page);
        }
        dock.setGrid(dockCols, 1);
        dock.removeAllViews();
        for (int c = 0; c < dockCols; c++) dock.addView(makeSlot(Item.DOCK, 0, c));
        homePager.setPage(Math.min(keep, pages - 1), false);
    }

    private FrameLayout makeSlot(int page, int row, int col) {
        FrameLayout slot = new FrameLayout(this);
        Item it = itemAt(page, row, col);
        View v = null;
        if (it != null) v = it.folder ? folderView(it, page != Item.DOCK) : homeAppView(it, page != Item.DOCK);
        if (v != null) {
            slot.addView(v, centered());
        } else {
            slot.setOnLongClickListener(x -> { enterEditMode(); return true; });
            slot.setOnClickListener(x -> { if (editMode) exitEditMode(); });
        }
        slot.setOnDragListener((x, e) -> onSlotDrag(slot, page, row, col, e));
        return slot;
    }

    private View homeAppView(Item it, boolean showLabel) {
        App a = apps.get(it.key);
        if (a == null) return null;
        boolean inv = isInvisible(a.key());
        View v = iconView(copy(a.icon), a.label, inv, showLabel);
        v.setOnClickListener(x -> launch(a, x));
        DragInfo di = new DragInfo();
        di.item = it;
        attachPress(v, inv, x -> homeAppMenu(x, it, a), () -> askPin(() -> invisibleMenu(a, it)), di);
        return v;
    }

    private View folderView(Item f, boolean showLabel) {
        View v = iconView(folderIcon(f), f.name, false, showLabel);
        v.setOnClickListener(x -> openFolder(f));
        DragInfo di = new DragInfo();
        di.item = f;
        attachPress(v, false, x -> folderMenu(x, f), null, di);
        return v;
    }

    /** Apps on the current tab (Personal or Work), minus hidden ones. */
    private List<App> drawerApps() {
        Set<String> hidden = getSet(KEY_HIDDEN);
        List<App> out = new ArrayList<>();
        for (App a : sorted)
            if (!hidden.contains(a.key()) && (a.personal == (tab == 0))) out.add(a);
        return out;
    }

    /** Every app on both tabs, for search. */
    private List<App> allVisibleApps() {
        Set<String> hidden = getSet(KEY_HIDDEN);
        List<App> out = new ArrayList<>();
        for (App a : sorted) if (!hidden.contains(a.key())) out.add(a);
        return out;
    }

    private void setTab(int t) {
        tab = t;
        drawerPager.setPage(0, false);
        renderDrawer();
    }

    private void updateTabs() {
        if (tabRow == null) return;
        if (!hasWork) tab = 0;
        tabRow.setVisibility(hasWork ? View.VISIBLE : View.GONE);
        tabPersonal.setAlpha(tab == 0 ? 1f : 0.6f);
        tabWork.setAlpha(tab == 1 ? 1f : 0.6f);
        tabPersonal.setPaintFlags(tab == 0 ? tabPersonal.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG
                : tabPersonal.getPaintFlags() & ~Paint.UNDERLINE_TEXT_FLAG);
        tabWork.setPaintFlags(tab == 1 ? tabWork.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG
                : tabWork.getPaintFlags() & ~Paint.UNDERLINE_TEXT_FLAG);
    }

    private void renderDrawer() {
        int keep = drawerPager.getPage();
        drawerPager.removeAllViews();
        updateTabs();
        List<App> list = drawerApps();
        int per = drawerCols * drawerRows;
        // Your copied Samsung order is for the Personal tab; Work is A to Z
        List<Item> drawerItems = tab == 0 ? this.drawerItems : new ArrayList<>();

        // What goes in each cell (cell number = page * per + row * cols + col)
        Map<Integer, Item> placed = new HashMap<>();
        Map<Integer, App> loose = new HashMap<>();
        Set<String> listed = new HashSet<>();
        int last = -1;
        for (Item it : drawerItems) {
            if (it.row >= drawerRows || it.col >= drawerCols || it.page < 0) continue;
            int idx = it.page * per + it.row * drawerCols + it.col;
            placed.put(idx, it);
            last = Math.max(last, idx);
            if (it.folder) listed.addAll(it.apps); else listed.add(it.key);
        }
        // Apps not in the copied layout (or all apps, if none) go at the end, A to Z
        int idx = last + 1;
        for (App a : list) {
            if (listed.contains(a.key())) continue;
            while (placed.containsKey(idx)) idx++;
            loose.put(idx, a);
            last = Math.max(last, idx);
            idx++;
        }

        int n = Math.max(1, last / per + 1);
        for (int p = 0; p < n; p++) {
            CellGrid g = new CellGrid(this, drawerCols, drawerRows);
            for (int i = 0; i < per; i++) {
                FrameLayout slot = new FrameLayout(this);
                int cell = p * per + i;
                Item it = placed.get(cell);
                View v = null;
                if (it != null) {
                    if (it.folder) v = drawerFolderView(it);
                    else if (apps.get(it.key) != null) v = drawerIcon(apps.get(it.key), true);
                } else if (loose.containsKey(cell)) {
                    v = drawerIcon(loose.get(cell), true);
                }
                if (v != null) slot.addView(v, centered());
                g.addView(slot);
            }
            drawerPager.addView(g);
        }
        drawerPager.setPage(Math.min(keep, n - 1), false);
        renderSearch();
    }

    private View drawerFolderView(Item f) {
        View v = iconView(folderIcon(f), f.name, false, true);
        v.setOnClickListener(x -> openFolder(f));
        attachPress(v, false, x -> {
            PopupMenu pm = new PopupMenu(this, x);
            pm.getMenu().add(0, 1, 0, "Rename");
            pm.setOnMenuItemClickListener(mi -> { renameFolder(f); return true; });
            pm.show();
            return pm;
        }, null, null);
        return v;
    }

    private View drawerIcon(App a, boolean allowInvisible) {
        boolean inv = allowInvisible && isInvisible(a.key());
        View v = iconView(copy(a.icon), a.label, inv, true);
        v.setOnClickListener(x -> {
            launch(a, x);
            ui.postDelayed(() -> closeDrawer(false), 400);
        });
        DragInfo di = new DragInfo();
        di.key = a.key();
        di.fromDrawer = true;
        attachPress(v, inv, x -> drawerMenu(x, a), () -> askPin(() -> invisibleMenu(a, null)), di);
        return v;
    }

    private void renderSearch() {
        if (drawerSearch == null) return;
        String q = drawerSearch.getText().toString().trim().toLowerCase(Locale.getDefault());
        if (q.isEmpty()) {
            searchGrid.setVisibility(View.GONE);
            drawerPager.setVisibility(View.VISIBLE);
            drawerDots.setVisibility(View.VISIBLE);
            return;
        }
        searchGrid.setGrid(drawerCols, drawerRows);
        searchGrid.removeAllViews();
        Set<String> inv = getSet(KEY_INVISIBLE);
        int max = drawerCols * drawerRows, n = 0;
        for (App a : allVisibleApps()) {
            if (n >= max) break;
            if (inv.contains(a.key())) continue; // invisible apps never show in search
            if (!a.label.toLowerCase(Locale.getDefault()).contains(q)) continue;
            FrameLayout slot = new FrameLayout(this);
            slot.addView(drawerIcon(a, false), centered());
            searchGrid.addView(slot);
            n++;
        }
        drawerPager.setVisibility(View.GONE);
        drawerDots.setVisibility(View.GONE);
        searchGrid.setVisibility(View.VISIBLE);
    }

    // =====================================================================
    // Touch: tap, long-press menu, or long-press-and-drag (like One UI)
    // =====================================================================

    private void attachPress(View v, boolean secret, Function<View, PopupMenu> menu,
                             Runnable secretMenu, DragInfo info) {
        final float[] down = new float[2];
        final boolean[] armed = {false};
        final boolean[] pendingPin = {false};
        final PopupMenu[] pm = {null};
        v.setOnTouchListener((x, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = e.getRawX();
                    down[1] = e.getRawY();
                    armed[0] = false;
                    pendingPin[0] = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (armed[0] && info != null && Math.hypot(e.getRawX() - down[0], e.getRawY() - down[1]) > slop * 2) {
                        armed[0] = false;
                        pendingPin[0] = false;
                        if (pm[0] != null) { pm[0].dismiss(); pm[0] = null; }
                        startDrag(x, info);
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    armed[0] = false;
                    if (pendingPin[0]) {
                        pendingPin[0] = false;
                        if (secretMenu != null) ui.post(secretMenu);
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    armed[0] = false;
                    pendingPin[0] = false;
                    break;
            }
            return false;
        });
        v.setOnLongClickListener(x -> {
            if (x.getParent() != null) x.getParent().requestDisallowInterceptTouchEvent(true);
            armed[0] = true;
            if (secret) pendingPin[0] = true;
            else pm[0] = menu.apply(x);
            return true;
        });
    }

    private void startDrag(View v, DragInfo info) {
        dragging = info;
        info.source = v;
        ClipData cd = ClipData.newPlainText("hush", "app");
        try {
            v.startDragAndDrop(cd, new View.DragShadowBuilder(v), info, View.DRAG_FLAG_OPAQUE);
        } catch (Exception e) {
            dragging = null;
            return;
        }
        v.setAlpha(0.25f);
        if (info.fromDrawer) ui.post(() -> closeDrawer(false));
        if (info.fromFolder != null) ui.post(this::closeFolder);
        if (editMode) exitEditMode();
    }

    private boolean onSlotDrag(FrameLayout slot, int page, int row, int col, DragEvent e) {
        switch (e.getAction()) {
            case DragEvent.ACTION_DRAG_STARTED:
                return true;
            case DragEvent.ACTION_DRAG_ENTERED:
                slot.setBackground(rounded(0x33FFFFFF, 18));
                if (page != Item.DOCK && (col == 0 || col == cols - 1)) scheduleFlip(col == 0 ? -1 : 1);
                return true;
            case DragEvent.ACTION_DRAG_EXITED:
                slot.setBackground(null);
                cancelFlip();
                return true;
            case DragEvent.ACTION_DROP:
                slot.setBackground(null);
                cancelFlip();
                if (dragging != null) handleDrop(dragging, page, row, col);
                return true;
            case DragEvent.ACTION_DRAG_ENDED:
                slot.setBackground(null);
                if (dragging != null) {
                    DragInfo d = dragging;
                    dragging = null;
                    if (d.source != null) d.source.setAlpha(1f);
                    cancelFlip();
                }
                return true;
        }
        return true;
    }

    /** Hold an app at the left/right edge to move to the next page. */
    private void scheduleFlip(int dir) {
        cancelFlip();
        flip = () -> {
            int target = homePager.getPage() + dir;
            if (target < 0) return;
            if (target >= pages) {
                pages++;
                saveLayout();
                renderHome();
            }
            homePager.setPage(target, true);
        };
        ui.postDelayed(flip, 650);
    }

    private void cancelFlip() {
        if (flip != null) ui.removeCallbacks(flip);
        flip = null;
    }

    private void toFolder(Item target, String key) {
        String first = target.key;
        target.folder = true;
        target.key = null;
        target.name = "Folder";
        target.apps = new ArrayList<>(Arrays.asList(first, key));
    }

    private void handleDrop(DragInfo di, int page, int row, int col) {
        // Moving a widget: needs a free block of cells, never the bottom bar
        if (di.item != null && di.item.isWidget()) {
            Item w = di.item;
            if (page == Item.DOCK) return;
            int r = Math.min(row, rows - w.spanY), c = Math.min(col, cols - w.spanX);
            if (!rectFree(page, r, c, w.spanX, w.spanY, w)) { toast("Not enough space there"); return; }
            w.page = page; w.row = r; w.col = c;
            saveLayout();
            ui.post(this::renderHome);
            return;
        }
        Item cover = page == Item.DOCK ? null : occupant(page, row, col);
        if (cover != null && cover.isWidget()) return; // a widget is in the way
        Item target = itemAt(page, row, col);
        if (di.item != null) {
            Item m = di.item;
            if (m == target) return;
            if (target == null) {
                m.page = page; m.row = row; m.col = col;
            } else if (!m.folder && target.folder) {
                if (!target.apps.contains(m.key)) target.apps.add(m.key);
                items.remove(m);
            } else if (!m.folder) {
                if (!m.key.equals(target.key)) toFolder(target, m.key);
                items.remove(m);
            } else {
                int p = m.page, r = m.row, c = m.col;
                m.page = target.page; m.row = target.row; m.col = target.col;
                target.page = p; target.row = r; target.col = c;
            }
        } else {
            String k = di.key;
            if (target == null) {
                items.add(Item.app(k, page, row, col));
            } else if (target.folder) {
                if (!target.apps.contains(k)) target.apps.add(k);
            } else if (!k.equals(target.key)) {
                toFolder(target, k);
            }
            if (di.fromFolder != null && di.fromFolder != target) di.fromFolder.apps.remove(k);
        }
        normalize();
        saveLayout();
        ui.post(this::renderHome);
    }

    // =====================================================================
    // Menus
    // =====================================================================

    private boolean needPin() {
        if (prefs.contains(KEY_PIN)) return false;
        setPinDialog(true);
        return true;
    }

    private PopupMenu homeAppMenu(View anchor, Item it, App a) {
        PopupMenu pm = new PopupMenu(this, anchor);
        Menu m = pm.getMenu();
        m.add(0, 1, 0, "Remove from Home");
        m.add(0, 2, 0, "Make invisible");
        m.add(0, 3, 0, "Hide app");
        m.add(0, 4, 0, "App info");
        pm.setOnMenuItemClickListener(mi -> {
            switch (mi.getItemId()) {
                case 1: items.remove(it); saveLayout(); renderHome(); break;
                case 2: setInvisible(a, true); break;
                case 3: hideApp(a); break;
                case 4: appInfo(a); break;
            }
            return true;
        });
        pm.show();
        return pm;
    }

    private PopupMenu folderMenu(View anchor, Item f) {
        PopupMenu pm = new PopupMenu(this, anchor);
        Menu m = pm.getMenu();
        m.add(0, 1, 0, "Rename");
        m.add(0, 2, 0, "Remove folder");
        pm.setOnMenuItemClickListener(mi -> {
            if (mi.getItemId() == 1) renameFolder(f);
            else { items.remove(f); saveLayout(); renderHome(); }
            return true;
        });
        pm.show();
        return pm;
    }

    private PopupMenu drawerMenu(View anchor, App a) {
        PopupMenu pm = new PopupMenu(this, anchor);
        Menu m = pm.getMenu();
        m.add(0, 1, 0, "Add to Home");
        m.add(0, 2, 0, "Make invisible");
        m.add(0, 3, 0, "Hide app");
        m.add(0, 4, 0, "App info");
        pm.setOnMenuItemClickListener(mi -> {
            switch (mi.getItemId()) {
                case 1:
                    int[] pos = firstEmpty();
                    items.add(Item.app(a.key(), pos[0], pos[1], pos[2]));
                    saveLayout();
                    renderHome();
                    toast("Added to Home");
                    break;
                case 2: setInvisible(a, true); break;
                case 3: hideApp(a); break;
                case 4: appInfo(a); break;
            }
            return true;
        });
        pm.show();
        return pm;
    }

    private PopupMenu folderAppMenu(View anchor, Item f, App a) {
        PopupMenu pm = new PopupMenu(this, anchor);
        Menu m = pm.getMenu();
        m.add(0, 1, 0, "Remove from folder");
        m.add(0, 2, 0, "Make invisible");
        m.add(0, 3, 0, "Hide app");
        m.add(0, 4, 0, "App info");
        pm.setOnMenuItemClickListener(mi -> {
            switch (mi.getItemId()) {
                case 1:
                    f.apps.remove(a.key());
                    int[] pos = firstEmpty();
                    items.add(Item.app(a.key(), pos[0], pos[1], pos[2]));
                    normalize();
                    saveLayout();
                    closeFolder();
                    break;
                case 2: closeFolder(); setInvisible(a, true); break;
                case 3: closeFolder(); hideApp(a); break;
                case 4: appInfo(a); break;
            }
            return true;
        });
        pm.show();
        return pm;
    }

    /** Menu for an invisible app (only after the PIN, since it shows the name). */
    private void invisibleMenu(App a, Item homeItem) {
        List<String> opts = new ArrayList<>(Arrays.asList("Make visible again", "Hide completely"));
        if (homeItem != null) opts.add("Remove from Home");
        opts.add("App info");
        new AlertDialog.Builder(this)
                .setTitle(a.label + " (invisible)")
                .setItems(opts.toArray(new String[0]), (d, w) -> {
                    String o = opts.get(w);
                    if (o.startsWith("Make visible")) setInvisible(a, false);
                    else if (o.startsWith("Hide")) hideApp(a);
                    else if (o.startsWith("Remove")) { items.remove(homeItem); saveLayout(); renderHome(); }
                    else appInfo(a);
                })
                .show();
    }

    private void setInvisible(App a, boolean on) {
        if (on && needPin()) return;
        Set<String> s = getSet(KEY_INVISIBLE);
        if (on) s.add(a.key()); else s.remove(a.key());
        putSet(KEY_INVISIBLE, s);
        renderAll();
        toast(on ? a.label + " is invisible. Tap its empty spot to open it." : a.label + " is visible again");
    }

    private void hideApp(App a) {
        if (needPin()) return;
        Set<String> h = getSet(KEY_HIDDEN);
        h.add(a.key());
        putSet(KEY_HIDDEN, h);
        Set<String> inv = getSet(KEY_INVISIBLE);
        inv.remove(a.key());
        putSet(KEY_INVISIBLE, inv);
        normalize();
        saveLayout();
        renderAll();
        toast(a.label + " is hidden. Find it in Home settings > Hidden apps.");
    }

    private void restore(App a) {
        Set<String> h = getSet(KEY_HIDDEN);
        h.remove(a.key());
        putSet(KEY_HIDDEN, h);
        Set<String> inv = getSet(KEY_INVISIBLE);
        inv.remove(a.key());
        putSet(KEY_INVISIBLE, inv);
        renderAll();
    }

    private void renameFolder(Item f) {
        EditText e = new EditText(this);
        e.setText(f.name);
        e.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("Folder name")
                .setView(padded(e))
                .setPositiveButton("Done", (d, w) -> {
                    f.name = e.getText().toString().trim();
                    saveLayout();
                    renderAll();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // =====================================================================
    // Folders
    // =====================================================================

    private void openFolder(Item f) {
        openFolder = f;
        folderLayer.removeAllViews();

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(rounded(0xF0262629, 28));
        panel.setPadding(dp(16), dp(16), dp(16), dp(16));
        panel.setClickable(true);

        folderTitle = new EditText(this);
        folderTitle.setText(f.name);
        folderTitle.setHint("Folder name");
        folderTitle.setHintTextColor(0x80FFFFFF);
        folderTitle.setTextColor(Color.WHITE);
        folderTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        folderTitle.setGravity(Gravity.CENTER);
        folderTitle.setSingleLine(true);
        folderTitle.setBackground(null);
        panel.addView(folderTitle, new LinearLayout.LayoutParams(-1, -2));

        List<App> list = new ArrayList<>();
        for (String k : f.apps) { App a = apps.get(k); if (a != null) list.add(a); }
        int fc = tablet ? 4 : 3;
        int fr = Math.max(1, (list.size() + fc - 1) / fc);
        int cellW = dp(tablet ? 112 : 92), cellH = iconPx + dp(50);
        CellGrid g = new CellGrid(this, fc, fr);
        for (int i = 0; i < fc * fr; i++) {
            FrameLayout slot = new FrameLayout(this);
            if (i < list.size()) {
                App a = list.get(i);
                boolean inv = isInvisible(a.key());
                View v = iconView(copy(a.icon), a.label, inv, true);
                v.setOnClickListener(x -> { launch(a, x); ui.postDelayed(this::closeFolder, 400); });
                DragInfo di = new DragInfo();
                di.key = a.key();
                di.fromFolder = f;
                attachPress(v, inv, x -> folderAppMenu(x, f, a), () -> askPin(() -> invisibleMenu(a, null)), di);
                slot.addView(v, centered());
            }
            g.addView(slot);
        }
        panel.addView(g, new LinearLayout.LayoutParams(fc * cellW, fr * cellH));

        folderLayer.addView(panel, centered());
        folderLayer.setVisibility(View.VISIBLE);
        panel.setScaleX(0.9f);
        panel.setScaleY(0.9f);
        panel.setAlpha(0f);
        panel.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(180);
    }

    private void closeFolder() {
        if (openFolder == null) return;
        openFolder.name = folderTitle.getText().toString().trim();
        openFolder = null;
        hideKeyboard();
        folderLayer.setVisibility(View.GONE);
        folderLayer.removeAllViews();
        saveLayout();
        if (dragging == null) renderAll();
    }

    // =====================================================================
    // Apps screen open/close
    // =====================================================================

    private void openDrawer() {
        if (drawerOpen) return;
        drawerOpen = true;
        drawerSearch.setText("");
        drawerPager.setPage(0, false);
        drawerLayer.setVisibility(View.VISIBLE);
        drawerLayer.setTranslationY(root.getHeight() * 0.2f);
        drawerLayer.setAlpha(0f);
        drawerLayer.animate().translationY(0).alpha(1f).setDuration(220);
        homeLayer.animate().alpha(0f).setDuration(220);
    }

    private void closeDrawer(boolean animate) {
        if (!drawerOpen) return;
        drawerOpen = false;
        hideKeyboard();
        drawerSearch.clearFocus();
        homeLayer.animate().alpha(1f).setDuration(200);
        if (animate) {
            drawerLayer.animate().translationY(root.getHeight() * 0.2f).alpha(0f).setDuration(200)
                    .withEndAction(() -> { if (!drawerOpen) drawerLayer.setVisibility(View.GONE); });
        } else {
            drawerLayer.animate().cancel();
            drawerLayer.setVisibility(View.GONE);
            homeLayer.animate().cancel();
            homeLayer.setAlpha(1f);
        }
    }

    // =====================================================================
    // Edit mode (long-press empty space)
    // =====================================================================

    private void enterEditMode() {
        if (editMode) return;
        editMode = true;
        homePager.animate().scaleX(0.84f).scaleY(0.84f).setDuration(200);
        editBar.setVisibility(View.VISIBLE);
    }

    private void exitEditMode() {
        if (!editMode) return;
        editMode = false;
        homePager.animate().scaleX(1f).scaleY(1f).setDuration(200);
        editBar.setVisibility(View.GONE);
    }

    private void addPage() {
        pages++;
        saveLayout();
        renderHome();
        homePager.setPage(pages - 1, true);
    }

    private void deletePage() {
        if (pages <= 1) { toast("You need at least one page"); return; }
        int p = homePager.getPage();
        boolean hasItems = false;
        for (Item it : items) if (it.page == p) { hasItems = true; break; }
        Runnable doIt = () -> {
            for (Item it : new ArrayList<>(items)) {
                if (it.page == p) items.remove(it);
                else if (it.page > p) it.page--;
            }
            pages--;
            saveLayout();
            renderHome();
        };
        if (!hasItems) { doIt.run(); return; }
        new AlertDialog.Builder(this)
                .setTitle("Delete this page?")
                .setMessage("Its apps come off Home but stay on the Apps screen.")
                .setPositiveButton("Delete", (d, w) -> doIt.run())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void settingsMenu() {
        String[] opts = {"Home screen grid", "Hidden apps", "Change PIN", "Make Hush my home screen",
                "Reset Home layout", "Copy my Samsung layout"};
        new AlertDialog.Builder(this)
                .setTitle("Home screen settings")
                .setItems(opts, (d, w) -> {
                    switch (w) {
                        case 0: gridMenu(); break;
                        case 1: askPin(this::openVault); break;
                        case 2: askPin(() -> setPinDialog(false)); break;
                        case 3: openHomeSettings(); break;
                        case 4:
                            new AlertDialog.Builder(this)
                                    .setTitle("Reset Home layout?")
                                    .setMessage("Your pages and folders go back to the starting layout. Hidden and invisible apps stay the same.")
                                    .setPositiveButton("Reset", (x, y) -> { seedLayout(); normalize(); saveLayout(); renderAll(); })
                                    .setNegativeButton("Cancel", null)
                                    .show();
                            break;
                        case 5: confirmImport(); break;
                    }
                })
                .show();
    }

    // =====================================================================
    // Copy my Samsung layout (made by Claude from screenshots)
    // =====================================================================

    private void confirmImport() {
        new AlertDialog.Builder(this)
                .setTitle("Copy my Samsung layout?")
                .setMessage("This replaces your Hush pages, folders and bottom bar with your Samsung layout. "
                        + "Hidden and invisible apps stay the same.")
                .setPositiveButton("Copy", (d, w) -> downloadLayout())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void downloadLayout() {
        toast("Getting your layout...");
        new Thread(() -> {
            String body = null;
            try {
                java.net.URL u = new java.net.URL(LAYOUT_URL + "?t=" + System.currentTimeMillis());
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) u.openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(15000);
                c.setUseCaches(false);
                if (c.getResponseCode() == 200) {
                    java.io.InputStream in = c.getInputStream();
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                    in.close();
                    body = new String(bo.toByteArray(), StandardCharsets.UTF_8);
                }
                c.disconnect();
            } catch (Exception ignored) {}
            final String b = body;
            ui.post(() -> applyImported(b));
        }).start();
    }

    /** Finds an installed app by its name ("Chrome") or "Name|package" if two apps share a name. */
    private String findKey(String spec) {
        if (spec == null) return null;
        String label = spec, pkg = null;
        int bar = spec.indexOf('|');
        if (bar >= 0) { label = spec.substring(0, bar).trim(); pkg = spec.substring(bar + 1).trim(); }
        if (pkg != null && !pkg.isEmpty()) {
            for (App a : sorted) if (a.main && a.pkg.equals(pkg)) return a.key();
        }
        for (App a : sorted) if (a.main && a.label.equalsIgnoreCase(label)) return a.key();
        for (App a : shortcuts) if (a.label.equalsIgnoreCase(label)) return a.key();
        String low = label.toLowerCase(Locale.getDefault());
        for (App a : sorted) if (a.main && a.label.toLowerCase(Locale.getDefault()).startsWith(low)) return a.key();
        return null;
    }

    // =====================================================================
    // Tabs, widgets
    // =====================================================================

    private TextView tabLabel(String text, int which) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(10), 0, dp(10));
        t.setOnClickListener(v -> setTab(which));
        return t;
    }

    private View widgetView(Item it) {
        AppWidgetProviderInfo info;
        try { info = awm.getAppWidgetInfo(it.widgetId); } catch (Exception e) { return null; }
        if (info == null) return null;
        View v;
        try { v = host.createView(this, it.widgetId, info); } catch (Exception e) { return null; }
        if (v instanceof HushWidgetView) {
            ((HushWidgetView) v).handler = new HushWidgetView.Handler() {
                @Override public void onLongPress(HushWidgetView w) { widgetMenu(w, it); }
                @Override public void onDragOut(HushWidgetView w) {
                    if (widgetPopup != null) { widgetPopup.dismiss(); widgetPopup = null; }
                    DragInfo di = new DragInfo();
                    di.item = it;
                    startDrag(w, di);
                }
            };
        }
        return v;
    }

    private void widgetMenu(View anchor, Item it) {
        PopupMenu pm = new PopupMenu(this, anchor);
        Menu m = pm.getMenu();
        m.add(0, 1, 0, "Resize");
        m.add(0, 2, 0, "Remove widget");
        pm.setOnMenuItemClickListener(mi -> {
            if (mi.getItemId() == 1) resizeWidget(it);
            else {
                try { host.deleteAppWidgetId(it.widgetId); } catch (Exception ignored) {}
                items.remove(it);
                saveLayout();
                renderHome();
            }
            return true;
        });
        pm.show();
        widgetPopup = pm;
    }

    private void resizeWidget(Item it) {
        String[] opts = {"Wider", "Narrower", "Taller", "Shorter"};
        new AlertDialog.Builder(this)
                .setTitle("Resize widget (" + it.spanX + " x " + it.spanY + ")")
                .setItems(opts, (d, w) -> {
                    int sx = it.spanX + (w == 0 ? 1 : w == 1 ? -1 : 0);
                    int sy = it.spanY + (w == 2 ? 1 : w == 3 ? -1 : 0);
                    if (sx < 1 || sy < 1 || !rectFree(it.page, it.row, it.col, sx, sy, it)) {
                        toast("Not enough space");
                    } else {
                        it.spanX = sx;
                        it.spanY = sy;
                        saveLayout();
                        renderHome();
                    }
                    resizeWidget(it); // keep the menu open for more changes
                })
                .setNegativeButton("Done", null)
                .show();
    }

    /** How many cells a widget needs. */
    private int[] spans(AppWidgetProviderInfo info) {
        int cw = Math.max(1, homePager.getWidth() / cols), ch = Math.max(1, homePager.getHeight() / rows);
        int sx = 0, sy = 0;
        if (Build.VERSION.SDK_INT >= 31) { sx = info.targetCellWidth; sy = info.targetCellHeight; }
        if (sx <= 0) sx = (int) Math.ceil(info.minWidth / (double) cw);
        if (sy <= 0) sy = (int) Math.ceil(info.minHeight / (double) ch);
        return new int[]{Math.max(1, Math.min(sx, cols)), Math.max(1, Math.min(sy, rows))};
    }

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Exception e) {
            return pkg;
        }
    }

    /** List of every widget on the tablet, with its icon, like Samsung's widget list. */
    private void widgetPicker() {
        List<AppWidgetProviderInfo> list = new ArrayList<>();
        try {
            for (UserHandle u : um.getUserProfiles()) list.addAll(awm.getInstalledProvidersForProfile(u));
        } catch (Exception e) {
            list.addAll(awm.getInstalledProviders());
        }
        PackageManager pm = getPackageManager();
        List<String> names = new ArrayList<>();
        Map<AppWidgetProviderInfo, String> nameOf = new HashMap<>();
        for (AppWidgetProviderInfo info : list) {
            int[] s = spans(info);
            String n = appLabel(info.provider.getPackageName()) + "  ·  " + info.loadLabel(pm)
                    + "  (" + s[0] + " x " + s[1] + ")";
            nameOf.put(info, n);
        }
        Collections.sort(list, (a, b) -> nameOf.get(a).compareToIgnoreCase(nameOf.get(b)));
        for (AppWidgetProviderInfo info : list) names.add(nameOf.get(info));
        if (list.isEmpty()) { toast("No widgets found"); return; }

        int density = getResources().getDisplayMetrics().densityDpi;
        BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return list.size(); }
            @Override public Object getItem(int p) { return list.get(p); }
            @Override public long getItemId(int p) { return p; }
            @Override public View getView(int p, View convert, ViewGroup parent) {
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(20), dp(10), dp(20), dp(10));
                ImageView iv = new ImageView(MainActivity.this);
                try { iv.setImageDrawable(list.get(p).loadIcon(MainActivity.this, density)); } catch (Exception ignored) {}
                row.addView(iv, new LinearLayout.LayoutParams(dp(40), dp(40)));
                TextView t = new TextView(MainActivity.this);
                t.setText(names.get(p));
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                t.setPadding(dp(16), 0, 0, 0);
                row.addView(t, new LinearLayout.LayoutParams(-1, -2));
                return row;
            }
        };
        new AlertDialog.Builder(this)
                .setTitle("Widgets")
                .setAdapter(adapter, (d, w) -> addWidget(list.get(w)))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void addWidget(AppWidgetProviderInfo info) {
        int id;
        try { id = host.allocateAppWidgetId(); } catch (Exception e) { toast("Couldn't add that widget"); return; }
        pendingWidgetId = id;
        pendingInfo = info;
        boolean ok;
        try { ok = awm.bindAppWidgetIdIfAllowed(id, info.getProfile(), info.provider, null); } catch (Exception e) { ok = false; }
        if (ok) {
            configureOrPlace();
            return;
        }
        // Android asks you once to let Hush add widgets
        Intent i = new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND);
        i.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        i.putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider);
        i.putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.getProfile());
        try {
            startActivityForResult(i, REQ_BIND);
        } catch (Exception e) {
            cancelPendingWidget();
            toast("Couldn't add that widget");
        }
    }

    private void configureOrPlace() {
        if (pendingInfo != null && pendingInfo.configure != null) {
            try {
                host.startAppWidgetConfigureActivityForResult(this, pendingWidgetId, 0, REQ_CONFIG, null);
                return;
            } catch (Exception ignored) {}
        }
        placeWidget();
    }

    private void placeWidget() {
        if (pendingWidgetId < 0 || pendingInfo == null) return;
        int[] s = spans(pendingInfo);
        int[] pos = findSpace(s[0], s[1], homePager.getPage());
        items.add(Item.widget(pendingWidgetId, pos[0], pos[1], pos[2], s[0], s[1]));
        pendingWidgetId = -1;
        pendingInfo = null;
        if (editMode) exitEditMode();
        saveLayout();
        renderHome();
        homePager.setPage(pos[0], true);
        toast("Widget added. Long-press it to move, resize or remove.");
    }

    private void cancelPendingWidget() {
        if (pendingWidgetId >= 0) {
            try { host.deleteAppWidgetId(pendingWidgetId); } catch (Exception ignored) {}
        }
        pendingWidgetId = -1;
        pendingInfo = null;
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_BIND) {
            if (res == RESULT_OK) configureOrPlace(); else cancelPendingWidget();
        } else if (req == REQ_CONFIG) {
            if (res == RESULT_OK) placeWidget(); else cancelPendingWidget();
        }
    }

    private void parseEntry(org.json.JSONObject x, int page, int row, int col,
                            List<Item> out, List<String> missing) throws org.json.JSONException {
        if (x.has("folder")) {
            List<String> keys = new ArrayList<>();
            JSONArray a = x.getJSONArray("apps");
            for (int i = 0; i < a.length(); i++) {
                String k = findKey(a.getString(i));
                if (k == null) missing.add(a.getString(i)); else keys.add(k);
            }
            if (!keys.isEmpty()) out.add(Item.folder(x.getString("folder"), keys, page, row, col));
        } else {
            String spec = x.getString("app");
            String k = findKey(spec);
            if (k == null) missing.add(spec); else out.add(Item.app(k, page, row, col));
        }
    }

    private void applyImported(String body) {
        if (body == null) {
            new AlertDialog.Builder(this)
                    .setTitle("Layout not ready yet")
                    .setMessage("Send Claude screenshots of each Samsung home screen page first. "
                            + "Then come back and tap this again.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        try {
            org.json.JSONObject o = new org.json.JSONObject(body);
            List<Item> out = new ArrayList<>();
            List<String> missing = new ArrayList<>();
            JSONArray pg = o.getJSONArray("pages");
            for (int p = 0; p < pg.length(); p++) {
                JSONArray entries = pg.getJSONArray(p);
                for (int i = 0; i < entries.length(); i++) {
                    org.json.JSONObject x = entries.getJSONObject(i);
                    parseEntry(x, p, x.getInt("r"), x.getInt("c"), out, missing);
                }
            }
            JSONArray dk = o.optJSONArray("dock");
            int dockN = 0;
            if (dk != null) {
                dockN = dk.length();
                for (int i = 0; i < dk.length(); i++) {
                    org.json.JSONObject x = dk.optJSONObject(i);
                    if (x == null) {
                        x = new org.json.JSONObject();
                        x.put("app", dk.getString(i));
                    }
                    parseEntry(x, Item.DOCK, 0, i, out, missing);
                }
            }
            // Apps screen (swipe up), optional
            List<Item> drawerOut = new ArrayList<>();
            org.json.JSONObject ap = o.optJSONObject("apps");
            if (ap != null) {
                JSONArray apg = ap.getJSONArray("pages");
                for (int p = 0; p < apg.length(); p++) {
                    JSONArray entries = apg.getJSONArray(p);
                    for (int i = 0; i < entries.length(); i++) {
                        org.json.JSONObject x = entries.getJSONObject(i);
                        parseEntry(x, p, x.getInt("r"), x.getInt("c"), drawerOut, missing);
                    }
                }
            }
            cols = o.optInt("cols", cols);
            rows = o.optInt("rows", rows);
            dockCols = Math.max(o.optInt("dockCols", Math.max(cols, dockN)), 1);
            drawerCols = ap != null ? ap.optInt("cols", cols) : cols;
            drawerRows = ap != null ? ap.optInt("rows", rows) : rows;
            pages = Math.max(1, pg.length());
            homePage = Math.max(0, Math.min(o.optInt("home", 0), pages - 1));
            items.clear();
            items.addAll(out);
            drawerItems.clear();
            drawerItems.addAll(drawerOut);
            normalize();
            saveLayout();
            renderAll();
            homePager.setPage(homePage, false);
            String msg = "Placed " + out.size() + " items on Home"
                    + (ap != null ? " and " + drawerOut.size() + " on the Apps screen." : ".");
            if (!missing.isEmpty()) msg += "\n\nCouldn't find: " + TextUtils.join(", ", missing);
            new AlertDialog.Builder(this)
                    .setTitle("Layout copied")
                    .setMessage(msg)
                    .setPositiveButton("OK", null)
                    .show();
        } catch (Exception e) {
            toast("That layout file has a problem. Tell Claude.");
        }
    }

    private void gridMenu() {
        final int[][] grids = tablet
                ? new int[][]{{5, 5}, {6, 5}, {6, 6}, {7, 5}}
                : new int[][]{{4, 5}, {4, 6}, {5, 5}, {5, 6}};
        String[] names = new String[grids.length];
        int checked = -1;
        for (int i = 0; i < grids.length; i++) {
            names[i] = grids[i][0] + " x " + grids[i][1];
            if (grids[i][0] == cols && grids[i][1] == rows) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle("Home screen grid")
                .setSingleChoiceItems(names, checked, (d, w) -> {
                    applyGrid(grids[w][0], grids[w][1]);
                    d.dismiss();
                })
                .show();
    }

    private void applyGrid(int c, int r) {
        cols = c;
        rows = r;
        if (drawerItems.isEmpty()) { drawerCols = c; drawerRows = r; }
        List<Item> overflow = new ArrayList<>();
        for (Item it : items) {
            if (it.page == Item.DOCK) { if (it.col >= dockCols) overflow.add(it); }
            else if (it.row >= rows || it.col >= cols) overflow.add(it);
        }
        for (Item it : overflow) {
            it.page = -99; // take it off the grid while finding a new spot
            int[] pos = firstEmpty();
            it.page = pos[0]; it.row = pos[1]; it.col = pos[2];
        }
        saveLayout();
        renderAll();
    }

    // =====================================================================
    // PIN + hidden apps
    // =====================================================================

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

    private void setPinDialog(boolean firstTime) {
        EditText field = pinField("New PIN (4+ digits)");
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(firstTime ? "Welcome to Hush" : "Change PIN")
                .setMessage(firstTime
                        ? "Pick a PIN. You'll need it to see hidden apps.\n\n"
                          + "Long-press any app to hide it or make it invisible.\n"
                          + "Hidden apps: long-press empty space > Settings > Hidden apps."
                        : "Enter your new PIN.")
                .setView(padded(field))
                .setCancelable(!firstTime)
                .setPositiveButton("Save PIN", null)
                .create();
        if (!firstTime) d.setButton(AlertDialog.BUTTON_NEGATIVE, "Cancel", (x, y) -> {});
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String pin = field.getText().toString().trim();
            if (pin.length() < 4) { toast("Use at least 4 digits"); return; }
            prefs.edit().putString(KEY_PIN, hash(pin)).apply();
            d.dismiss();
            toast("PIN saved");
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
            if (hash(field.getText().toString().trim()).equals(prefs.getString(KEY_PIN, ""))) {
                d.dismiss();
                onSuccess.run();
            } else {
                field.setText("");
                toast("Wrong PIN");
            }
        }));
        showKeyboard(d);
        d.show();
    }

    private void askMakeHome() {
        new AlertDialog.Builder(this)
                .setTitle("Make Hush your home screen?")
                .setMessage("On the next screen, choose Hush as your Home app.")
                .setPositiveButton("Set it up", (d, w) -> openHomeSettings())
                .setNegativeButton("Later", null)
                .show();
    }

    private void openVault() {
        Set<String> hidden = getSet(KEY_HIDDEN), inv = getSet(KEY_INVISIBLE);
        List<App> list = new ArrayList<>();
        for (App a : sorted) if (hidden.contains(a.key()) || inv.contains(a.key())) list.add(a);
        for (App a : shortcuts) if (hidden.contains(a.key()) || inv.contains(a.key())) list.add(a);
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("Hidden & invisible apps")
                .setNegativeButton("Close", null);
        if (list.isEmpty()) {
            b.setMessage("Nothing hidden yet. Long-press any app to hide it or make it invisible.");
        } else {
            String[] labels = new String[list.size()];
            for (int i = 0; i < labels.length; i++) {
                App a = list.get(i);
                labels[i] = inv.contains(a.key()) ? a.label + "  (invisible)" : a.label;
            }
            b.setItems(labels, (d, w) -> {
                App a = list.get(w);
                new AlertDialog.Builder(this)
                        .setTitle(a.label)
                        .setItems(new String[]{"Open", "Unhide / make visible"}, (x, which) -> {
                            if (which == 0) launch(a, null);
                            else { restore(a); toast(a.label + " is back"); }
                        })
                        .show();
            });
        }
        b.show();
    }
}
