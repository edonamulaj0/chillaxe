package com.cyphera.chillaxe.device

import com.cyphera.chillaxe.device.RestrictionPlan.CONFIG_PRIVATE_DNS
import com.cyphera.chillaxe.device.RestrictionPlan.CONFIG_VPN
import com.cyphera.chillaxe.device.RestrictionPlan.DEBUGGING
import com.cyphera.chillaxe.device.RestrictionPlan.UNKNOWN_SOURCES_GLOBALLY
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestrictionPlanTest {

    private fun plan(lock: Boolean, sdk: Int = 35, vpn: Boolean = true, dns: Boolean = true, update: Boolean = false) =
        RestrictionPlan.restrictions(sdk, lock, vpn, dns, update)

    @Test fun releaseLocksDevFeaturesUnlessUpdateWindowIsOpen() {
        assertTrue(plan(lock = true).containsAll(setOf(DEBUGGING, UNKNOWN_SOURCES_GLOBALLY)))
        val open = plan(lock = true, update = true)
        assertFalse(DEBUGGING in open)
        assertFalse(UNKNOWN_SOURCES_GLOBALLY in open)
    }

    @Test fun vpnAndDnsLocksOnlyAfterTheyAreSet() {
        assertFalse(CONFIG_VPN in plan(lock = false, vpn = false))
        assertFalse(CONFIG_PRIVATE_DNS in plan(lock = false, dns = false))
        assertTrue(plan(lock = false).containsAll(setOf(CONFIG_VPN, CONFIG_PRIVATE_DNS)))
    }

    @Test fun baselineAndPrivateSpace() {
        val r = plan(lock = false)
        assertTrue(
            r.containsAll(
                setOf(
                    "no_safe_boot", "no_factory_reset", "no_add_user", "no_add_managed_profile",
                    "no_add_private_profile", "no_config_date_time",
                ),
            ),
        )
        assertFalse("no_add_private_profile" in plan(lock = false, sdk = 34))
    }

    @Test fun everythingPlannedIsClearedOnExit() {
        val r = plan(lock = true)
        assertEquals(r, r intersect RestrictionPlan.ALL)
    }
}
