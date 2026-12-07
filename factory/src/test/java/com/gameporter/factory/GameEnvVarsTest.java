package com.gameporter.factory;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class GameEnvVarsTest {

    @Test
    public void frameCapBecomesDxvkFrameRate() {
        Game g = new Game();
        g.fpsCap = 30;
        assertEquals("DXVK_FRAME_RATE=30", g.engineEnvVars());
    }

    @Test
    public void capOverridesATypedFrameRateAndKeepsOtherVars() {
        Game g = new Game();
        g.fpsCap = 45;
        g.envVars = "  DXVK_HUD=fps   DXVK_FRAME_RATE=60 junk MESA_EXTENSION_MAX_YEAR=2003 ";
        assertEquals("DXVK_HUD=fps MESA_EXTENSION_MAX_YEAR=2003 DXVK_FRAME_RATE=45", g.engineEnvVars());
    }

    @Test
    public void noCapNoVars() {
        assertEquals("", new Game().engineEnvVars());
    }
}
