package com.yisroel.hush;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Something placed on the home screen or dock: an app or a folder. */
public class Item {
    public static final int DOCK = -1;

    public boolean folder;
    public String key;          // app (when not a folder)
    public String name = "";    // folder name
    public List<String> apps = new ArrayList<>(); // folder contents
    public int page, row, col;
    public int widgetId = -1;   // a live widget when >= 0
    public int spanX = 1, spanY = 1;

    public boolean isWidget() { return widgetId >= 0; }

    public static Item widget(int id, int page, int row, int col, int sx, int sy) {
        Item i = new Item();
        i.widgetId = id;
        i.page = page;
        i.row = row;
        i.col = col;
        i.spanX = sx;
        i.spanY = sy;
        return i;
    }

    public static Item app(String key, int page, int row, int col) {
        Item i = new Item();
        i.key = key;
        i.page = page;
        i.row = row;
        i.col = col;
        return i;
    }

    public static Item folder(String name, List<String> apps, int page, int row, int col) {
        Item i = new Item();
        i.folder = true;
        i.name = name;
        i.apps = new ArrayList<>(apps);
        i.page = page;
        i.row = row;
        i.col = col;
        return i;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("f", folder);
        o.put("p", page);
        o.put("r", row);
        o.put("c", col);
        if (folder) {
            o.put("n", name);
            o.put("a", new JSONArray(apps));
        } else if (isWidget()) {
            o.put("w", widgetId);
            o.put("sx", spanX);
            o.put("sy", spanY);
        } else {
            o.put("k", key);
        }
        return o;
    }

    public static Item fromJson(JSONObject o) throws JSONException {
        Item i = new Item();
        i.folder = o.optBoolean("f", false);
        i.page = o.getInt("p");
        i.row = o.getInt("r");
        i.col = o.getInt("c");
        if (i.folder) {
            i.name = o.optString("n", "");
            JSONArray a = o.optJSONArray("a");
            if (a != null) for (int k = 0; k < a.length(); k++) i.apps.add(a.getString(k));
        } else if (o.has("w")) {
            i.widgetId = o.getInt("w");
            i.spanX = o.optInt("sx", 1);
            i.spanY = o.optInt("sy", 1);
        } else {
            i.key = o.getString("k");
        }
        return i;
    }
}
