package com.gameporter.factory;

import org.json.JSONException;
import org.json.JSONObject;

/** Everything GamePorter knows about one game app. */
public final class Game {

    public static final String DEFAULT_ENGINE_PACKAGE = "com.winlator.cmod";
    public static final String DEFAULT_ENGINE_ACTIVITY = "com.winlator.cmod.XServerDisplayActivity";

    public String name = "";
    public String packageName = "";
    public String androidExePath = "";
    public String windowsExePath = "";
    public int containerId = 1;
    public boolean iconFit;          // false = fill the icon shape, true = show the whole image

    // Per-game overrides passed to Winlator Cmod. Empty = use the container's setting.
    public String screenSize = "";
    public String dxwrapper = "";
    public String box64Preset = "";
    public String execArgs = "";
    public boolean fullscreenStretched;

    public String enginePackage = DEFAULT_ENGINE_PACKAGE;
    public String engineActivity = DEFAULT_ENGINE_ACTIVITY;

    /** Stored in GamePorter's own list. */
    public JSONObject toJson() throws JSONException {
        JSONObject o = appConfig();
        o.put("androidExePath", androidExePath);
        o.put("iconFit", iconFit);
        o.put("screenSize", screenSize);
        o.put("dxwrapper", dxwrapper);
        o.put("box64Preset", box64Preset);
        o.put("execArgs", execArgs);
        o.put("fullscreenStretched", fullscreenStretched);
        return o;
    }

    public static Game fromJson(JSONObject o) {
        Game g = new Game();
        g.name = o.optString("name");
        g.packageName = o.optString("packageName");
        g.androidExePath = o.optString("androidExePath");
        g.windowsExePath = o.optString("windowsExePath");
        g.containerId = o.optInt("containerId", 1);
        g.iconFit = o.optBoolean("iconFit");
        g.screenSize = o.optString("screenSize");
        g.dxwrapper = o.optString("dxwrapper");
        g.box64Preset = o.optString("box64Preset");
        g.execArgs = o.optString("execArgs");
        g.fullscreenStretched = o.optBoolean("fullscreenStretched");
        g.enginePackage = o.optString("enginePackage", DEFAULT_ENGINE_PACKAGE);
        g.engineActivity = o.optString("engineActivity", DEFAULT_ENGINE_ACTIVITY);
        return g;
    }

    /** Becomes assets/game.json inside the generated app (read by the template's LaunchActivity). */
    public JSONObject appConfig() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("name", name);
        o.put("packageName", packageName);
        o.put("windowsExePath", windowsExePath);
        o.put("containerId", containerId);
        o.put("enginePackage", enginePackage);
        o.put("engineActivity", engineActivity);
        JSONObject extras = new JSONObject();
        if (!screenSize.isEmpty()) extras.put("screenSize", screenSize);
        if (!dxwrapper.isEmpty()) extras.put("dxwrapper", dxwrapper);
        if (!box64Preset.isEmpty()) extras.put("box64Preset", box64Preset);
        if (!execArgs.isEmpty()) extras.put("execArgs", execArgs);
        if (fullscreenStretched) extras.put("fullscreenStretched", "1");
        o.put("extras", extras);
        return o;
    }
}
