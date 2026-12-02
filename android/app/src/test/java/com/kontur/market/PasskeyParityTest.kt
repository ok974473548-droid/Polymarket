package com.kontur.market

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PasskeyParityTest {
    @Test
    fun loginRequestsChallengeAndSendsOnlyTheSignedFields() = runBlocking {
        val options = JSONObject("""{"challenge":"fixture_challenge","rpId":"localhost","allowCredentials":[]}""")
        val requests = mutableListOf<Pair<String, JSONObject>>()
        val post: suspend (String, JSONObject) -> Any = { path, body ->
            requests += path to body
            if (requests.size == 1) options else JSONObject().put("ok", true)
        }
        passkeyAuthenticate(post) { received ->
            assertEquals(options, received)
            JSONObject("""
                {"id":"fixture_id","rawId":"raw","type":"public-key",
                "response":{"clientDataJSON":"fixture_client","authenticatorData":"fixture_auth","signature":"fixture_sig","userHandle":"ignored"}}
            """.trimIndent())
        }
        assertEquals(listOf("/api/passkey/login/options", "/api/passkey/login"), requests.map { it.first })
        assertEquals(0, requests[0].second.length())
        val body = requests[1].second
        assertEquals(setOf("id", "clientDataJSON", "authenticatorData", "signature"), body.keys().asSequence().toSet())
        assertEquals("fixture_id", body.getString("id"))
        assertEquals("fixture_client", body.getString("clientDataJSON"))
        assertEquals("fixture_auth", body.getString("authenticatorData"))
        assertEquals("fixture_sig", body.getString("signature"))
    }

    @Test
    fun registrationAndDeletionReturnActualKeysFromTheServer() = runBlocking {
        val requests = mutableListOf<Pair<String, JSONObject>>()
        val post: suspend (String, JSONObject) -> Any = { path, body ->
            requests += path to body
            when (path) {
                "/api/passkey/register/options" -> JSONObject("""{"challenge":"fixture_registration","excludeCredentials":[]}""")
                "/api/passkey/register" -> JSONObject("""{"ok":true,"keys":[{"id":"fixture_id","name":"Android"}]}""")
                else -> JSONObject("""{"ok":true,"keys":[]}""")
            }
        }
        val keys = passkeyRegister(post) {
            assertEquals("fixture_registration", it.getString("challenge"))
            JSONObject("""{"id":"ignored","response":{"clientDataJSON":"fixture_client","attestationObject":"fixture_attestation"}}""")
        }.getJSONArray("keys")
        assertEquals("fixture_id", keys.getJSONObject(0).getString("id"))
        assertEquals(listOf("/api/passkey/register/options", "/api/passkey/register"), requests.map { it.first })
        assertEquals("Android", requests[1].second.getString("name"))
        assertEquals("fixture_attestation", requests[1].second.getString("attestationObject"))
        assertEquals("fixture_client", requests[1].second.getString("clientDataJSON"))
        assertTrue(deleteAndroidPasskey("fixture_id", post).isEmpty())
        assertEquals("/api/passkey/delete", requests.last().first)
        assertEquals("fixture_id", requests.last().second.getString("id"))
    }

    @Test
    fun cancelledDeviceCeremonyNeverSubmitsAnAuthentication() = runBlocking {
        val calls = mutableListOf<String>()
        val cancelled = kotlin.runCatching {
            passkeyAuthenticate({ path, _ ->
                calls += path
                JSONObject("""{"challenge":"fixture"}""")
            }) {
                throw CancellationException("Отменено")
            }
        }.exceptionOrNull()
        assertTrue(cancelled is CancellationException)
        assertEquals(listOf("/api/passkey/login/options"), calls)
    }
}
