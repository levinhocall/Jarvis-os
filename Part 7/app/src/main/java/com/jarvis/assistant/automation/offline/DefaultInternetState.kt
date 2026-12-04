package com.jarvis.assistant.automation.offline

/** Reducer used only by the serialized Android default-network callback. */
internal class DefaultInternetState<T : Any> {
    private var default: T? = null
    private var validated = false
    private var blocked = false

    val online: Boolean get() = default != null && validated && !blocked

    fun available(network: T) {
        if (default == network) return
        default = network
        validated = false
        blocked = false
    }

    fun capabilities(network: T, hasValidatedInternet: Boolean) {
        if (default == network) validated = hasValidatedInternet
    }

    fun blocked(network: T, isBlocked: Boolean) {
        if (default == network) blocked = isBlocked
    }

    fun lost(network: T) {
        if (default != network) return
        default = null
        validated = false
        blocked = false
    }
}
