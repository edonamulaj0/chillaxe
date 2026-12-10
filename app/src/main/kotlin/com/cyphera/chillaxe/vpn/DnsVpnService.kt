package com.cyphera.chillaxe.vpn

import android.net.VpnService

/** Placeholder; the DNS filter is built in milestone (h). */
class DnsVpnService : VpnService() {
    companion object {
        fun stopRunning() = SiteFilter.markDown()
    }
}
