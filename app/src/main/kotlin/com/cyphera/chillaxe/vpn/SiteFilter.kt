package com.cyphera.chillaxe.vpn

import com.cyphera.chillaxe.dns.DomainMatcher
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Process-wide state shared between the VPN service and the UI. */
object SiteFilter {
    private val _running = MutableStateFlow(false)

    /** True while the DNS tunnel is established. */
    val running: StateFlow<Boolean> = _running.asStateFlow()

    @Volatile var matcher: DomainMatcher = DomainMatcher(emptySet())

    /** Blocked site requests not yet written to settings. Only a count is kept. */
    val pendingBlocked = AtomicLong(0)

    fun markUp() {
        _running.value = true
    }

    fun markDown() {
        _running.value = false
    }
}
