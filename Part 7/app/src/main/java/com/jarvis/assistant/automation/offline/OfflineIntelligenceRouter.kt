package com.jarvis.assistant.automation.offline

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import androidx.core.content.getSystemService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentLinkedQueue

enum class CapabilityAvailability {
    AVAILABLE_OFFLINE,
    REQUIRES_INTERNET,
    UNSUPPORTED
}

data class DeferredAction(
    val id: String = java.util.UUID.randomUUID().toString(),
    val actionType: String,
    val payload: String,
    val isConsequential: Boolean = false,
    val timestamp: Long = System.currentTimeMillis(),
    val retryCount: Int = 0
)

object OfflineIntelligenceRouter {
    private const val TAG = "OfflineRouter"

    private val _isOnline = MutableStateFlow(false)
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val deferredQueue = ConcurrentLinkedQueue<DeferredAction>()
    @Volatile private var deferredActionExecutor: ((DeferredAction) -> Boolean)? = null
    @Volatile private var isNetworkCallbackRegistered = false

    @Synchronized
    fun init(context: Context) {
        if (isNetworkCallbackRegistered) return
        val manager = context.getSystemService<ConnectivityManager>() ?: return
        val tracker = DefaultInternetState<Network>()
        try {
            // Seed before registering. Following callbacks are delivered serially by Android.
            manager.activeNetwork?.let { existing ->
                tracker.available(existing)
                manager.getNetworkCapabilities(existing)?.let {
                    tracker.capabilities(existing, it.hasValidatedInternet())
                }
            }
            _isOnline.value = tracker.online
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    tracker.available(network)
                    publish()
                }

                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    tracker.capabilities(network, capabilities.hasValidatedInternet())
                    publish()
                }

                override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
                    tracker.blocked(network, blocked)
                    publish()
                }

                override fun onLost(network: Network) {
                    tracker.lost(network)
                    publish()
                }

                private fun publish() {
                    val online = tracker.online
                    val reconnected = online && !_isOnline.value
                    _isOnline.value = online
                    if (reconnected) processDeferredQueue()
                }
            })
            isNetworkCallbackRegistered = true
        } catch (_: SecurityException) {
            Log.w(TAG, "Network state not available to JARVIS.")
            _isOnline.value = false
        } catch (_: RuntimeException) {
            Log.w(TAG, "Network callback could not be registered.")
            _isOnline.value = false
        }
    }

    private fun NetworkCapabilities.hasValidatedInternet(): Boolean =
        hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

    /**
     * Determines whether an intent/action can be handled completely offline.
     */
    fun classifyCapability(intentText: String): CapabilityAvailability {
        val lower = intentText.lowercase()
        return when {
            // Hardware, status, battery, volume, torch
            lower.contains("battery") || lower.contains("volume") || lower.contains("torch") ||
            lower.contains("flashlight") || lower.contains("time") || lower.contains("waqt") ->
                CapabilityAvailability.AVAILABLE_OFFLINE

            // Local notes and recall
            lower.contains("remember") || lower.contains("yaad rakhna") || lower.contains("recall") ->
                CapabilityAvailability.AVAILABLE_OFFLINE

            // Web search or cloud AI
            lower.contains("search") || lower.contains("google") || lower.contains("who is") ||
            lower.contains("latest news") || lower.contains("weather") ->
                CapabilityAvailability.REQUIRES_INTERNET

            else -> if (_isOnline.value) CapabilityAvailability.AVAILABLE_OFFLINE else CapabilityAvailability.REQUIRES_INTERNET
        }
    }

    /**
     * Generates honest status feedback for the user based on connectivity.
     */
    fun getOfflineStatusMessage(userName: String = "Sir"): String {
        return if (_isOnline.value) {
            "Internet connection available, $userName. Individual online services may still be unavailable."
        } else {
            "Internet connection not verified, $userName. JARVIS will try local features where available."
        }
    }

    /**
     * Safely enqueues a deferred action.
     * Consequential actions (e.g. messaging, financial, deletion) are marked as requiring re-approval.
     */
    fun enqueueDeferredAction(actionType: String, payload: String, isConsequential: Boolean): Boolean {
        if (deferredQueue.size >= 50) {
            Log.w(TAG, "Deferred queue full; dropping action '$actionType'")
            return false
        }
        val item = DeferredAction(
            actionType = actionType,
            payload = payload,
            isConsequential = isConsequential
        )
        deferredQueue.offer(item)
        Log.i(TAG, "Enqueued deferred action '$actionType' (consequential=$isConsequential)")
        return true
    }

    fun getPendingDeferredActions(): List<DeferredAction> = deferredQueue.toList()

    /**
     * Installs the real executor used to resume safe deferred operations.
     * A missing handler means the queue is retained; items are never silently discarded.
     */
    fun setDeferredActionExecutor(executor: ((DeferredAction) -> Boolean)?) {
        deferredActionExecutor = executor
    }

    /**
     * Processes only non-consequential items for which the registered executor confirms success.
     * Consequential actions remain queued until a separate approval flow handles them.
     */
    fun processPendingDeferredActions(): Int {
        val executor = deferredActionExecutor ?: return 0
        var processed = 0
        for (item in deferredQueue.toList()) {
            if (item.isConsequential) {
                continue
            }
            val completed = try {
                executor(item)
            } catch (error: Exception) {
                Log.w(TAG, "Deferred action '${item.actionType}' failed; keeping it queued.", error)
                false
            }
            if (completed && deferredQueue.remove(item)) {
                processed++
            }
        }
        return processed
    }

    private fun processDeferredQueue() {
        val count = deferredQueue.size
        if (count == 0) return
        val processed = processPendingDeferredActions()
        Log.i(TAG, "Network returned: processed $processed of $count deferred actions; remaining items stay queued.")
        deferredQueue.filter { it.isConsequential }.forEach { item ->
            Log.w(TAG, "Deferred consequential action '${item.actionType}' requires fresh user approval after reconnect.")
        }
    }

    internal fun clearForTest() {
        deferredQueue.clear()
        deferredActionExecutor = null
        _isOnline.value = false
    }
}
