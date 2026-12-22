package ca.traintimes.shared.schedule

import ca.traintimes.shared.models.GoNetwork
import ca.traintimes.shared.models.Route
import ca.traintimes.shared.models.Station

/**
 * The station picker's stations on Android (TT-303, D166): GO's network shipped in the app, so the picker opens at once
 * and offline, before the timetable has downloaded. A route's line is the one whose trains call at both stations.
 */
object GoNetworkStations : StationRepository {
    override suspend fun stations(): List<Station> = GoNetwork.stations

    override suspend fun route(from: Station, to: Station): Route {
        // The saved route's stations carry only id and name: take the network's, with their lines.
        fun known(station: Station) = GoNetwork.stations.firstOrNull { it.id == station.id } ?: station
        return Route(known(from), known(to), GoNetwork.lineServing(from.id, to.id))
    }
}
