package com.gameporter.factory;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** The list of game apps you've made, plus each one's source icon, for editing and rebuilding. */
public final class GameStore {

    private final SharedPreferences prefs;
    private final File iconDir;

    public GameStore(Context context) {
        prefs = context.getSharedPreferences("games", Context.MODE_PRIVATE);
        iconDir = new File(context.getFilesDir(), "icons");
    }

    public synchronized List<Game> all() {
        List<Game> games = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString("list", "[]"));
            for (int i = 0; i < arr.length(); i++) games.add(Game.fromJson(arr.getJSONObject(i)));
        } catch (JSONException ignored) {
        }
        return games;
    }

    public synchronized void save(Game game, Bitmap icon) throws IOException, JSONException {
        List<Game> games = all();
        JSONArray arr = new JSONArray();
        boolean replaced = false;
        for (Game g : games) {
            if (g.packageName.equals(game.packageName)) {
                arr.put(game.toJson());
                replaced = true;
            } else {
                arr.put(g.toJson());
            }
        }
        if (!replaced) arr.put(game.toJson());
        prefs.edit().putString("list", arr.toString()).apply();

        if (icon != null) {
            if (!iconDir.isDirectory() && !iconDir.mkdirs()) throw new IOException("Can't create " + iconDir);
            try (FileOutputStream out = new FileOutputStream(iconFile(game.packageName))) {
                icon.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
        }
    }

    public synchronized void remove(String packageName) {
        JSONArray arr = new JSONArray();
        for (Game g : all()) {
            if (g.packageName.equals(packageName)) continue;
            try {
                arr.put(g.toJson());
            } catch (JSONException ignored) {
            }
        }
        prefs.edit().putString("list", arr.toString()).apply();
        //noinspection ResultOfMethodCallIgnored
        iconFile(packageName).delete();
    }

    public Bitmap icon(String packageName) {
        File f = iconFile(packageName);
        return f.isFile() ? BitmapFactory.decodeFile(f.getPath()) : null;
    }

    private File iconFile(String packageName) {
        return new File(iconDir, packageName + ".png");
    }
}
