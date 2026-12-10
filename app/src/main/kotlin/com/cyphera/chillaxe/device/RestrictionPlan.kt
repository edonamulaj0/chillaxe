package com.cyphera.chillaxe.device

/**
 * Which user restrictions to hold. Pure, so the debug/release gate can be unit-tested.
 * Keys are the string values of the UserManager.DISALLOW_* constants.
 */
object RestrictionPlan {
    const val SAFE_BOOT = "no_safe_boot"
    const val FACTORY_RESET = "no_factory_reset"
    const val ADD_USER = "no_add_user"
    const val ADD_MANAGED_PROFILE = "no_add_managed_profile"
    const val ADD_PRIVATE_PROFILE = "no_add_private_profile" // API 35+
    const val CONFIG_DATE_TIME = "no_config_date_time"
    const val CONFIG_VPN = "no_config_vpn"
    const val CONFIG_PRIVATE_DNS = "disallow_config_private_dns" // sic: the one key without "no_"
    const val DEBUGGING = "no_debugging_features"
    const val UNKNOWN_SOURCES_GLOBALLY = "no_install_unknown_sources_globally"

    /** Every restriction Chillaxe may ever add. Exit clears all of them. */
    val ALL: Set<String> = setOf(
        SAFE_BOOT, FACTORY_RESET, ADD_USER, ADD_MANAGED_PROFILE, ADD_PRIVATE_PROFILE, CONFIG_DATE_TIME,
        CONFIG_VPN, CONFIG_PRIVATE_DNS, DEBUGGING, UNKNOWN_SOURCES_GLOBALLY,
    )

    /**
     * @param lockDevFeatures BuildConfig.LOCK_DEV_FEATURES: true only in release builds.
     * @param vpnAlwaysOn the site filter is already set as the always-on VPN.
     * @param privateDnsSet Private DNS has been set to automatic.
     * @param updateWindowOpen the owner unlocked "Allow update" and it hasn't expired.
     */
    fun restrictions(
        sdkInt: Int,
        lockDevFeatures: Boolean,
        vpnAlwaysOn: Boolean,
        privateDnsSet: Boolean,
        updateWindowOpen: Boolean,
    ): Set<String> = buildSet {
        add(SAFE_BOOT)
        add(FACTORY_RESET)
        add(ADD_USER)
        add(ADD_MANAGED_PROFILE)
        if (sdkInt >= 35) add(ADD_PRIVATE_PROFILE)
        add(CONFIG_DATE_TIME)
        if (vpnAlwaysOn) add(CONFIG_VPN)
        if (privateDnsSet) add(CONFIG_PRIVATE_DNS)
        // Debug builds must never add these, so development over ADB stays possible.
        if (lockDevFeatures && !updateWindowOpen) {
            add(DEBUGGING)
            add(UNKNOWN_SOURCES_GLOBALLY)
        }
    }
}
