package com.cyphera.chillaxe

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.room.Room
import com.cyphera.chillaxe.data.ChillaxeDb
import com.cyphera.chillaxe.data.Settings
import com.cyphera.chillaxe.device.DevicePolicy
import com.cyphera.chillaxe.device.Inventory
import com.cyphera.chillaxe.device.UsageReader
import com.cyphera.chillaxe.engine.Actions
import com.cyphera.chillaxe.engine.Enforcer
import com.cyphera.chillaxe.engine.Scheduler
import com.cyphera.chillaxe.engine.TimerWatch
import com.cyphera.chillaxe.dns.DomainMatcher
import com.cyphera.chillaxe.vpn.SiteFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Manual dependency injection: one graph per process. */
class Graph(val app: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db: ChillaxeDb = Room.databaseBuilder(app, ChillaxeDb::class.java, ChillaxeDb.NAME).build()
    val settings = Settings(app)
    val policy = DevicePolicy(app)
    val inventory = Inventory(app)
    val usage = UsageReader(app)
    val enforcer = Enforcer(app, db, settings, policy, inventory, usage)
    val scheduler = Scheduler(app)
    val timers = TimerWatch(app, scope, enforcer)
    val actions = Actions(this)

    /** Starts a sweep on a background thread. */
    fun sweepAsync(reason: String, full: Boolean = true) {
        scope.launch {
            enforcer.sweep(reason, full)
            timers.onSweep(enforcer.snapshot.value)
        }
    }
}

class ChillaxeApp : Application() {
    lateinit var graph: Graph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = Graph(this)

        // PACKAGE_ADDED and friends are implicit broadcasts: they can't be declared in the
        // manifest, so they're registered here, for as long as the process lives.
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(
            this,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    graph.enforcer.invalidateInventory()
                    graph.sweepAsync("package ${intent.action}")
                }
            },
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        // Keep the site filter's block list in step with the database.
        graph.scope.launch {
            graph.db.sites().observe().collect { sites ->
                SiteFilter.matcher = DomainMatcher(sites.mapTo(HashSet()) { it.domain })
            }
        }

        graph.timers.start()
        graph.scheduler.schedulePeriodic()
        graph.sweepAsync("process start")
    }
}

val Context.graph: Graph get() = (applicationContext as ChillaxeApp).graph
