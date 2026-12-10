package com.cyphera.chillaxe.device

import com.cyphera.chillaxe.BuildConfig
import org.junit.Assert.assertTrue
import org.junit.Test

/** Release-only test source: the release build does lock USB debugging and unknown sources. */
class ReleaseGateTest {
    @Test fun releaseBuildLocksDevFeatures() {
        assertTrue(BuildConfig.LOCK_DEV_FEATURES)
        val r = RestrictionPlan.restrictions(35, BuildConfig.LOCK_DEV_FEATURES, true, true, false)
        assertTrue(RestrictionPlan.DEBUGGING in r)
        assertTrue(RestrictionPlan.UNKNOWN_SOURCES_GLOBALLY in r)
    }
}
