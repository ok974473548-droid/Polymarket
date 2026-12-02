package com.kontur.market

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/** The active session form accepts a single request until the previous one completes. */
internal class SiteSessionCommands(private val api: Api) {
    private val inFlight = MutableStateFlow(false)
    val sending = inFlight.asStateFlow()

    suspend fun login(username: String, password: String): Boolean =
        submit("/api/auth/login", JSONObject().put("username", username.trim()).put("password", password))

    suspend fun setup(username: String, password: String): Boolean =
        submit("/api/auth/setup", JSONObject().put("username", username).put("password", password))

    suspend fun logout(): Boolean = submit("/api/auth/logout", JSONObject())

    private suspend fun submit(path: String, body: JSONObject): Boolean {
        if (!inFlight.compareAndSet(false, true)) return false
        try {
            api.post(path, body)
            return true
        } finally {
            inFlight.value = false
        }
    }
}
