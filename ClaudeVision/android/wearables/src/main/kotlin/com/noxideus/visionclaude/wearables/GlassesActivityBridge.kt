package com.noxideus.visionclaude.wearables

import android.app.Activity
import android.content.Intent
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.types.Permission
import com.meta.wearable.dat.core.types.PermissionStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.lang.ref.WeakReference
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the glasses need from the activity: Meta AI is opened from it (registration, the
 * glasses camera permission), and Meta AI comes back to it through the `visionclaude` link
 * (PARITY H3–H5). `MainActivity` attaches itself in `onCreate`.
 */
@Singleton
class GlassesActivityBridge @Inject constructor() {

    private var activity: WeakReference<ComponentActivity>? = null
    private var permissionLauncher: ActivityResultLauncher<Permission>? = null

    /** Meta's guide: one permission request at a time. */
    private val permissionMutex = Mutex()

    @Volatile
    private var waiting: CompletableDeferred<PermissionStatus>? = null

    /**
     * Refused in Meta AI during this process. Opening Meta AI leaves the app, which stops the
     * glasses, and coming back starts them again: without this, a refusal would open Meta AI
     * again at once. Only the user's retry ([allowPermissionPrompts]) asks again.
     */
    private val refused = mutableSetOf<Permission>()
    private var requesting: Permission? = null

    /** From `onCreate`: activity results must be registered before the activity starts. */
    fun attach(activity: ComponentActivity) {
        this.activity = WeakReference(activity)
        if (!GlassesSdk.ready) return
        permissionLauncher = activity.registerForActivityResult(Wearables.RequestPermissionContract()) { result ->
            val status = result.getOrDefault(PermissionStatus.Denied)
            Log.d(TAG, "Meta AI permission answer: ${if (status is PermissionStatus.Granted) "granted" else "denied"}")
            requesting?.let { if (status is PermissionStatus.Granted) refused -= it else refused += it }
            requesting = null
            waiting?.complete(status)
        }
        activity.lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onDestroy(owner: LifecycleOwner) {
                    if (this@GlassesActivityBridge.activity?.get() === activity) {
                        this@GlassesActivityBridge.activity = null
                        permissionLauncher = null
                    }
                }
            },
        )
    }

    /**
     * From `onCreate` and `onNewIntent` (Meta's guide): a registration that Meta AI started goes
     * on at once; any other intent is ignored.
     */
    fun handleIntent(activity: Activity, intent: Intent) {
        if (!GlassesSdk.ready) return
        Wearables.handleIntent(intent) { request ->
            Log.d(TAG, "registration request from Meta AI")
            request.continueRegistration(activity).onFailure { error, _ ->
                Log.w(TAG, "registration did not continue: ${error.description}")
            }
        }.onFailure { error, _ -> Log.w(TAG, "Meta AI link not handled: ${error.description}") }
    }

    /** Runs [block] with the attached activity; null when there is none. */
    fun <T> withActivity(block: (Activity) -> T): T? = activity?.get()?.let(block)

    /**
     * Asks Meta AI for a glasses permission (PARITY H5). Denied without asking after a refusal in
     * this process; null when no activity can ask.
     */
    suspend fun requestPermission(permission: Permission): PermissionStatus? = permissionMutex.withLock {
        if (permission in refused) return PermissionStatus.Denied
        val launcher = permissionLauncher ?: return null
        val deferred = CompletableDeferred<PermissionStatus>()
        waiting = deferred
        requesting = permission
        try {
            launcher.launch(permission)
            deferred.await()
        } finally {
            waiting = null
        }
    }

    /** The user asked to try again: a refused permission may be asked for once more. */
    fun allowPermissionPrompts() = refused.clear()

    private companion object {
        const val TAG = "VisionClaude"
    }
}
