package com.noxideus.noxivision.di

import android.util.Log
import com.noxideus.noxivision.core.model.ApplicationScope
import com.noxideus.noxivision.core.model.BackgroundSession
import com.noxideus.noxivision.core.model.BatteryOptimization
import com.noxideus.noxivision.core.model.Clock
import com.noxideus.noxivision.core.model.LocationSource
import com.noxideus.noxivision.core.model.Navigator
import com.noxideus.noxivision.core.model.NetworkMonitor
import com.noxideus.noxivision.core.model.PermissionChecker
import com.noxideus.noxivision.core.model.PermissionCoordinator
import com.noxideus.noxivision.core.model.PermissionRequester
import com.noxideus.noxivision.core.network.ConnectionTester
import com.noxideus.noxivision.core.network.RoutingTransport
import com.noxideus.noxivision.core.network.ServerTester
import com.noxideus.noxivision.core.network.SessionTransport
import com.noxideus.noxivision.core.network.channel.ChannelTransport
import com.noxideus.noxivision.core.network.gateway.GatewayTransport
import com.noxideus.noxivision.core.network.health.HealthChecker
import com.noxideus.noxivision.core.network.health.HealthProbe
import com.noxideus.noxivision.platform.AndroidBatteryOptimization
import com.noxideus.noxivision.platform.AndroidLocationSource
import com.noxideus.noxivision.platform.AndroidNetworkMonitor
import com.noxideus.noxivision.platform.AndroidPermissionChecker
import com.noxideus.noxivision.platform.GoogleMapsNavigator
import com.noxideus.noxivision.service.SessionServiceLauncher
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

/** Wiring for the pure-JVM `core:network` and the platform implementations. */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    @ApplicationScope
    fun applicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** One shared client (ARCHITECTURE.md §2). LAN connects are fast; 5 s is generous. */
    @Provides
    @Singleton
    fun okHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .pingInterval(30, TimeUnit.SECONDS) // iOS pings every 30 s (PARITY A3)
        .build()

    /** Channel or Gateway, picked on each Connect (PROTOCOL.md §3). Logs never show the token or key (ServerEndpoint redacts them). */
    @Provides
    @Singleton
    fun sessionTransport(
        client: OkHttpClient,
        healthChecker: HealthChecker,
        @ApplicationScope scope: CoroutineScope,
    ): SessionTransport {
        val log: (String) -> Unit = { Log.d(LOG_TAG, it) }
        return RoutingTransport(
            channel = ChannelTransport(client = client, scope = scope, log = log),
            gateway = GatewayTransport(client = client, health = healthChecker, scope = scope, log = log),
            health = healthChecker,
            scope = scope,
            log = log,
        )
    }

    @Provides
    @Singleton
    fun healthChecker(client: OkHttpClient): HealthChecker = HealthProbe(client)

    @Provides
    @Singleton
    fun serverTester(client: OkHttpClient, healthChecker: HealthChecker): ServerTester =
        ConnectionTester(client, healthChecker)

    @Provides
    fun clock(): Clock = Clock(System::currentTimeMillis)

    @Provides
    @Singleton
    fun permissionRequester(): PermissionRequester = PermissionCoordinator()

    private const val LOG_TAG = "NoxiVision"
}

@Module
@InstallIn(SingletonComponent::class)
abstract class PlatformModule {
    @Binds
    abstract fun permissionChecker(impl: AndroidPermissionChecker): PermissionChecker

    @Binds
    abstract fun networkMonitor(impl: AndroidNetworkMonitor): NetworkMonitor

    @Binds
    abstract fun backgroundSession(impl: SessionServiceLauncher): BackgroundSession

    @Binds
    abstract fun batteryOptimization(impl: AndroidBatteryOptimization): BatteryOptimization

    @Binds
    abstract fun locationSource(impl: AndroidLocationSource): LocationSource

    @Binds
    abstract fun navigator(impl: GoogleMapsNavigator): Navigator
}
