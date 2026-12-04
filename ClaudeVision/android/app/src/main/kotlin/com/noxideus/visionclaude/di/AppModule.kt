package com.noxideus.visionclaude.di

import android.util.Log
import com.noxideus.visionclaude.core.model.ApplicationScope
import com.noxideus.visionclaude.core.model.Clock
import com.noxideus.visionclaude.core.model.NetworkMonitor
import com.noxideus.visionclaude.core.model.PermissionChecker
import com.noxideus.visionclaude.core.model.PermissionCoordinator
import com.noxideus.visionclaude.core.model.PermissionRequester
import com.noxideus.visionclaude.core.network.ClaudeTransport
import com.noxideus.visionclaude.core.network.ConnectionTester
import com.noxideus.visionclaude.core.network.ServerTester
import com.noxideus.visionclaude.core.network.channel.ChannelTransport
import com.noxideus.visionclaude.core.network.health.HealthChecker
import com.noxideus.visionclaude.core.network.health.HealthProbe
import com.noxideus.visionclaude.platform.AndroidNetworkMonitor
import com.noxideus.visionclaude.platform.AndroidPermissionChecker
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

    @Provides
    @Singleton
    fun claudeTransport(
        client: OkHttpClient,
        @ApplicationScope scope: CoroutineScope,
    ): ClaudeTransport = ChannelTransport(
        client = client,
        scope = scope,
        log = { Log.d(LOG_TAG, it) }, // never logs the token (ServerEndpoint redacts it)
    )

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

    private const val LOG_TAG = "VisionClaude"
}

@Module
@InstallIn(SingletonComponent::class)
abstract class PlatformModule {
    @Binds
    abstract fun permissionChecker(impl: AndroidPermissionChecker): PermissionChecker

    @Binds
    abstract fun networkMonitor(impl: AndroidNetworkMonitor): NetworkMonitor
}
