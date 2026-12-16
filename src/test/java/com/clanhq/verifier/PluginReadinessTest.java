package com.clanhq.verifier;

import org.junit.Test;

import static org.junit.Assert.assertFalse;

public class PluginReadinessTest
{
    @Test
    public void screenshotsAndPlaytimeRequireExplicitOptIn()
    {
        ClanHQVerifierConfig config = new ClanHQVerifierConfig() { };
        assertFalse(config.bingoScreenshotsEnabled());
        assertFalse(config.bingoPlaytimeEnabled());
    }
}
