package com.expressive.music.data.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun `detects newer semantic versions`() {
        assertTrue(AppUpdater.isNewerVersion("v2.1.0", "2.0.1"))
        assertTrue(AppUpdater.isNewerVersion("v2.0.2", "2.0.1-debug"))
        assertTrue(AppUpdater.isNewerVersion("3.0.0", "2.9.9"))
    }

    @Test
    fun `ignores equal or older versions`() {
        assertFalse(AppUpdater.isNewerVersion("v2.1.0", "2.1.0"))
        assertFalse(AppUpdater.isNewerVersion("v2.1.0", "2.1.0-debug"))
        assertFalse(AppUpdater.isNewerVersion("v2.0.0", "2.1.0"))
    }
}
