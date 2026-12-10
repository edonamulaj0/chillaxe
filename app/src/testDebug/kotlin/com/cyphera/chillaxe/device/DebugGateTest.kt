package com.cyphera.chillaxe.device

import com.cyphera.chillaxe.BuildConfig
import org.junit.Assert.assertFalse
import org.junit.Test

/** Debug-only test source: checks the debug build's own flag. */
class DebugGateTest {
    @Test fun debugBuildNeverLocksDevFeatures() {
        assertFalse(BuildConfig.LOCK_DEV_FEATURES)
        val r = RestrictionPlan.restrictions(35, BuildConfig.LOCK_DEV_FEATURES, true, true, false)
        assertFalse(RestrictionPlan.DEBUGGING in r)
        assertFalse(RestrictionPlan.UNKNOWN_SOURCES_GLOBALLY in r)
    }
}
