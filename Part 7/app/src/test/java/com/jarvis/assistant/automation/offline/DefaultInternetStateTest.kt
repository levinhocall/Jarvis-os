package com.jarvis.assistant.automation.offline

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultInternetStateTest {
    @Test fun requiresValidatedDefaultNetworkAndRespectsAppBlocking() {
        val internet = DefaultInternetState<String>()
        assertFalse(internet.online)
        internet.available("wifi")
        assertFalse(internet.online)
        internet.capabilities("wifi", true)
        assertTrue(internet.online)
        internet.blocked("wifi", true)
        assertFalse(internet.online)
        internet.blocked("wifi", false)
        assertTrue(internet.online)
        internet.capabilities("wifi", false)
        assertFalse(internet.online)
    }

    @Test fun lateCallbacksFromOldNetworkCannotOverrideCurrentDefault() {
        val internet = DefaultInternetState<String>()
        internet.available("wifi")
        internet.capabilities("wifi", true)
        internet.available("cellular")
        internet.capabilities("wifi", true)
        assertFalse(internet.online)
        internet.capabilities("cellular", true)
        internet.blocked("wifi", true)
        internet.lost("wifi")
        assertTrue(internet.online)
        internet.lost("cellular")
        assertFalse(internet.online)
    }
}
