package com.gameporter.factory;

import org.json.JSONException;
import org.json.JSONObject;

/** Everything GamePorter knows about one game app. */
public final class Game {

    public String name = "";
    public String packageName = "";
    public String androidExePath = "";
    public String windowsExePath = "";
    public int containerId = 1;
    public boolean iconFit;          // false = fill the icon shape, true = show the whole image

    // Per-game overrides passed to the engine. Empty / 0 = use the container's setting.
    public String screenSize = "";
    public String dxwrapper = "";
    public String box64Preset = "";
    public String execArgs = "";
    public boolean fullscreenStretched;
    public int fpsCap;               // DXVK frame-rate limit, 0 = off
    public String envVars = "";      // extra "KEY=value KEY2=value" pairs

    public String enginePackage = Engine.CMOD.packageName;
    public String engineActivity = Engine.CMOD.activity;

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
        o.put("fpsCap", fpsCap);
        o.put("envVarsUser", envVars);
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
        g.fpsCap = o.optInt("fpsCap", 0);
        g.envVars = o.optString("envVarsUser");
        g.enginePackage = o.optString("enginePackage", Engine.CMOD.packageName);
        g.engineActivity = o.optString("engineActivity", Engine.CMOD.activity);
        return g;
    }

    /** Becomes assets/game.json inside the generated app (read by the template's LaunchActivity). */
    public JSONObject appConfig() throws JSONException {
        Engine.Preset preset = Engine.byPackage(enginePackage);
        JSONObject o = new JSONObject();
        o.put("name", name);
        o.put("packageName", packageName);
        o.put("windowsExePath", windowsExePath);
        o.put("containerId", containerId);
        o.put("enginePackage", enginePackage);
        o.put("engineActivity", engineActivity);
        o.put("engineName", preset != null ? preset.name : "the engine");

        JSONObject extras = new JSONObject();
        if (!screenSize.isEmpty()) extras.put("screenSize", screenSize);
        if (!dxwrapper.isEmpty()) {
            // WinSys and Winlator Mali have one combined "DXVK+VKD3D" choice; plain "vkd3d" means nothing to them.
            boolean combined = preset != null && preset.combinedDxvkVkd3d;
            extras.put("dxwrapper", combined && dxwrapper.equals("vkd3d") ? "dxvk+vkd3d" : dxwrapper);
        }
        if (!box64Preset.isEmpty()) extras.put("box64Preset", box64Preset);
        if (!execArgs.isEmpty()) extras.put("execArgs", execArgs);
        if (fullscreenStretched) extras.put("fullscreenStretched", "1");
        String env = engineEnvVars();
        if (!env.isEmpty()) extras.put("envVars", env);
        o.put("extras", extras);
        return o;
    }

    /** Extra environment variables for this game, added on top of the container's. */
    String engineEnvVars() {
        StringBuilder sb = new StringBuilder();
        for (String part : envVars.trim().split("\\s+")) {
            if (part.isEmpty() || !part.contains("=")) continue;
            if (fpsCap > 0 && part.startsWith("DXVK_FRAME_RATE=")) continue; // the cap setting wins
            sb.append(part).append(' ');
        }
        if (fpsCap > 0) sb.append("DXVK_FRAME_RATE=").append(fpsCap);
        return sb.toString().trim();
    }
}
