package ca.traintimes.shared.alerts

import ca.traintimes.shared.realtime.Relay
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * The phone as the alert server knows it (the iPhone's `InstallationRegistration`, D162 on Android): its FCM token,
 * the clock it reads and `platform: android`, so the server sends its pushes through FCM. `startToken` (the same FCM
 * token) says the app draws the departure card (TT-310, D172), so the server starts it; `liveActivities` is Settings'
 * Lock Screen card switch (D136): false and the server starts and follows no card.
 */
@Serializable
data class InstallationRegistration(
    val deviceToken: String,
    /** "12h" or "24h", for the times in the server's notifications. */
    val timeFormat: String,
    val environment: String = "production",
    val platform: String = "android",
    val startToken: String? = null,
    val liveActivities: Boolean? = null,
)

/**
 * What the app tells the server about a departure card (the iPhone's `LiveActivityReport`, TT-178, D110, D118):
 * `handedOff` once the rider answered "On board?" (the server sends nothing more for the train), `removed` once the card
 * went with its alert or the rider swiped it away (nothing follows it until the alert is saved again). The automatic
 * ride's watch (TT-242, D120; TT-316 on Android) sends `holds` (true: hold the question's buzz; false: let it go) and
 * `asked` (the question was answered silently: the phone stayed, or the app could not tell with the app in front). Null
 * fields stay out of the JSON.
 */
@Serializable
data class ActivityReport(
    val tripId: String,
    val serviceDate: String,
    val originId: String,
    val destinationId: String,
    val token: String? = null,
    val handedOff: Boolean? = null,
    val removed: Boolean? = null,
    val asked: Boolean? = null,
    val holds: Boolean? = null,
)

/** The alert server's rules API (the iPhone's `AlertServer`, TT-140, D38). */
interface AlertServer {
    suspend fun register(registration: InstallationRegistration, installation: String)
    suspend fun save(rule: AlertRule, installation: String)
    suspend fun delete(ruleId: String, installation: String)
    suspend fun rules(installation: String): List<AlertRuleStatus>
    suspend fun reportActivity(report: ActivityReport, installation: String)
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

    override suspend fun reportActivity(report: ActivityReport, installation: String) {
        send("PUT", "v1/installations/$installation/activities", json.encodeToString(ActivityReport.serializer(), report))
    }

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
