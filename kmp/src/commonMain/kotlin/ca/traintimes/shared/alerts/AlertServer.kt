package ca.traintimes.shared.alerts

import ca.traintimes.shared.realtime.Relay
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * The phone as the alert server knows it (the iPhone's `InstallationRegistration`, D162 on Android): its FCM token,
 * the clock it reads and `platform: android`, so the server sends its pushes through FCM. No `startToken` until the
 * Android app draws the departure card (TT-310).
 */
@Serializable
data class InstallationRegistration(
    val deviceToken: String,
    /** "12h" or "24h", for the times in the server's notifications. */
    val timeFormat: String,
    val environment: String = "production",
    val platform: String = "android",
)

/** The alert server's rules API (the iPhone's `AlertServer`, TT-140, D38). */
interface AlertServer {
    suspend fun register(registration: InstallationRegistration, installation: String)
    suspend fun save(rule: AlertRule, installation: String)
    suspend fun delete(ruleId: String, installation: String)
    suspend fun rules(installation: String): List<AlertRuleStatus>
}

/** The server answered with an error: 404 is an installation it does not know (register again, then retry). */
sealed class AlertServerException(message: String) : Exception(message) {
    class UnknownInstallation : AlertServerException("unknownInstallation")
    class Status(val code: Int) : AlertServerException("status $code")
}

/** One request out with its answer, for writes (the reads' `HttpGet` cannot send a body). */
fun interface HttpSend {
    /** [body] is JSON or null; any status comes back, a dead connection throws. */
    suspend fun send(method: String, url: String, body: String?): HttpReply
}

data class HttpReply(val status: Int, val body: String)

/** The alert server over HTTP (the iPhone's `HTTPAlertServer`), paths and JSON as the iPhone sends them. */
class HttpAlertServer(private val http: HttpSend, private val base: String = Relay.PRODUCTION) : AlertServer {
    override suspend fun register(registration: InstallationRegistration, installation: String) {
        send("PUT", "v1/installations/$installation", json.encodeToString(InstallationRegistration.serializer(), registration))
    }

    override suspend fun save(rule: AlertRule, installation: String) {
        send("PUT", "v1/installations/$installation/rules/${rule.id}", json.encodeToString(AlertRule.serializer(), rule))
    }

    override suspend fun delete(ruleId: String, installation: String) {
        send("DELETE", "v1/installations/$installation/rules/$ruleId", null)
    }

    override suspend fun rules(installation: String): List<AlertRuleStatus> =
        json.decodeFromString(RuleList.serializer(), send("GET", "v1/installations/$installation/rules", null)).rules

    @Serializable
    private data class RuleList(val rules: List<AlertRuleStatus>)

    private suspend fun send(method: String, path: String, body: String?): String {
        val reply = http.send(method, "$base/$path", body)
        if (reply.status !in 200..299) {
            throw if (reply.status == 404) AlertServerException.UnknownInstallation() else AlertServerException.Status(reply.status)
        }
        return reply.body
    }

    companion object {
        /** Every field written, nothing unknown read: the rule body the server checks. */
        val json = Json {
            encodeDefaults = true
            ignoreUnknownKeys = true
            explicitNulls = false
        }

        /** The rules kept on the phone, each with its last state (the iPhone's `Stored`). */
        fun encodeStored(stored: List<StoredRule>): String = json.encodeToString(ListSerializer(StoredRule.serializer()), stored)

        fun decodeStored(text: String): List<StoredRule> =
            runCatching { json.decodeFromString(ListSerializer(StoredRule.serializer()), text) }.getOrDefault(emptyList())

        /** A list of ids as JSON, for what the app keeps on the phone. */
        fun encodeIds(ids: List<String>): String = json.encodeToString(ListSerializer(String.serializer()), ids)

        fun decodeIds(text: String): List<String> =
            runCatching { json.decodeFromString(ListSerializer(String.serializer()), text) }.getOrDefault(emptyList())
    }
}

/** A rule as the phone keeps it, with the state it last had. */
@Serializable
data class StoredRule(val rule: AlertRule, val state: AlertRuleState)
