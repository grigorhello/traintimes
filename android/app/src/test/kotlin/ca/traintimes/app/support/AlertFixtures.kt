package ca.traintimes.app.support

import android.content.SharedPreferences
import ca.traintimes.app.alerts.AlertBellModel
import ca.traintimes.app.alerts.AlertRules
import ca.traintimes.app.alerts.AlertsViewModel
import ca.traintimes.app.alerts.NotificationPermission
import ca.traintimes.app.alerts.NotificationPermissions
import ca.traintimes.app.design.HapticPlaying
import ca.traintimes.shared.alerts.ActivityReport
import ca.traintimes.shared.alerts.AlertRule
import ca.traintimes.shared.alerts.AlertRuleStatus
import ca.traintimes.shared.alerts.AlertServer
import ca.traintimes.shared.alerts.AlertServerException
import ca.traintimes.shared.alerts.InstallationRegistration
import ca.traintimes.shared.models.AppClock
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.schedule.ScheduleRepository
import ca.traintimes.shared.models.Trip
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking

/** The alert server in memory (the iPhone's `FakeAlertServer`): what was sent, and a switch to fail. */
class FakeAlertServer : AlertServer {
    val registrations = mutableListOf<InstallationRegistration>()
    val saved = mutableListOf<AlertRule>()
    val deleted = mutableListOf<String>()
    /** The departure card's reports (TT-310). */
    val reports = mutableListOf<ActivityReport>()
    var statuses: List<AlertRuleStatus> = emptyList()
    var fails = false

    /** The next save answers 404, as for an installation the server lost. */
    var forgetsInstallation = false

    override suspend fun register(registration: InstallationRegistration, installation: String) {
        if (fails) throw AlertServerException.Status(503)
        registrations += registration
    }

    override suspend fun save(rule: AlertRule, installation: String) {
        if (fails) throw AlertServerException.Status(503)
        if (forgetsInstallation) {
            forgetsInstallation = false
            throw AlertServerException.UnknownInstallation()
        }
        saved += rule
    }

    override suspend fun delete(ruleId: String, installation: String) {
        if (fails) throw AlertServerException.Status(503)
        deleted += ruleId
    }

    override suspend fun rules(installation: String): List<AlertRuleStatus> {
        if (fails) throw AlertServerException.Status(503)
        return statuses
    }

    override suspend fun reportActivity(report: ActivityReport, installation: String) {
        if (fails) throw AlertServerException.Status(503)
        reports += report
    }
}

/** Android's notification permission, with the rider's answer to its dialog. */
class FakePermissions(
    var current: NotificationPermission = NotificationPermission.ALLOWED,
    var answer: NotificationPermission = NotificationPermission.ALLOWED,
) : NotificationPermissions {
    var asked = 0

    override fun current() = current

    override suspend fun ask(): NotificationPermission {
        asked += 1
        current = answer
        return answer
    }
}

/** My trains on the canvas's fixture: Oakville to Union, Thursday 5 November 2026. */
object AlertFixtures {
    const val TOKEN = "fcm-token-0123456789-0123456789-0123456789"
    val route: Route = ScheduleFixtures.route

    /** The fixture day's trains: 7:32, 7:58 express, 8:21, 8:50. */
    val trips: List<Trip> by lazy { runBlocking { ScheduleFixtures.repository().trips(route, ScheduleFixtures.day) } }

    fun trip(time: String): Trip = trips.first { it.key == TripDetailsFixtures.key(time) }

    fun rules(
        scope: CoroutineScope,
        server: FakeAlertServer = FakeAlertServer(),
        permissions: FakePermissions = FakePermissions(),
        preferences: SharedPreferences? = null,
    ) = AlertRules(server, { TOKEN }, permissions, scope, preferences)

    fun bells(rules: AlertRules, scope: CoroutineScope, haptics: HapticPlaying = FakeHaptics()) =
        AlertBellModel(rules, haptics, scope, refusalDelayMs = 0)

    fun tab(
        rules: AlertRules,
        bells: AlertBellModel,
        clock: AppClock = ScheduleFixtures.clock(),
        repository: ScheduleRepository = ScheduleFixtures.repository(),
        haptics: HapticPlaying = FakeHaptics(),
        shownRoute: Route? = route,
    ) = AlertsViewModel(rules, repository, clock, haptics, shownRoute = { shownRoute }, bells = bells)
}
