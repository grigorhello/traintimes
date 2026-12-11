import Foundation

/// What one timeline card shows (TT-113, TT-157), with every time already formatted by the one formatter (D17).
/// Three fixed rows (D50): time and Express bolt; countdown and platform with the trip length; status and arrival.
struct DepartureCard: Hashable, Identifiable {
    let id: TripKey
    /// The next usable train: 34 pt time, solid marker and "in N min" (once its platform number is posted, TT-248).
    let isNext: Bool
    /// "7:32 AM": the expected departure, else the scheduled one.
    let time: String
    /// A late train's scheduled departure, struck after `time` (TT-273, D141): "7:32 AM" while the expected departure is
    /// 1 min or more after it, a departed train too; nil on time, cancelled or stop skipped, and with no expected time
    /// (offline, stale, another day).
    let scheduledTime: String?
    /// The estimated arrival when the feed gives one, else the scheduled one; always labelled "Arrival" on the card. On the
    /// train you ride, the ride's own arrival at your stop (TT-256, D130).
    let arrivalTime: String
    /// "40 min": arrival minus departure of the two times the card shows.
    let tripLength: String
    let status: TripStatus
    /// Next train only, and only once its platform number is posted (TT-248, D125; nil beside the dash): "in 11 min", or
    /// "Departing" under 1 min and while the train stands at its platform past its time (TT-233). The Alerts tab sets it
    /// on every card from 60 min before it leaves, also only with a posted number (TT-253, D129).
    var relativeTime: String?
    /// The Alerts tab's card (TT-253, D129): when its train runs, in grey where the countdown goes while there is none:
    /// "Today", "Tomorrow", "Monday", "Fri 6". Never on Schedule.
    var dayWord: String?
    /// The Alerts tab's card of an alert switched off (TT-253, D129): the time in grey; the other rows stay as they are.
    var isQuiet = false
    /// The platform's pill (TT-199): "2", or the "—" placeholder until GO publishes it (the pill then shows a dash).
    let platformValue: String
    let hasPlatform: Bool
    /// The next train is within 15 min of leaving and still waiting for its platform: the dash pill pulses
    /// (`Departure.awaitsPlatform`, TT-162, D55).
    let awaitsPlatform: Bool
    /// From the stopping-pattern rule (D35); every other card shows the struck bolt.
    let isExpress: Bool
    /// Cancelled or stop skipped (TT-114): red x marker, struck times, no bell, no bolt, never the lead.
    let isCancelled: Bool
    /// Cancelled card: "Next usable below", when a usable train follows it.
    let note: String?
    /// The train's name, its scheduled departure (D9): "7:32 AM", for the bell's label (TT-141).
    let trainName: String
    /// The train has left (TT-203, D86): on Today by the boarding rule (TT-233, D114: it moved off its station, the feed
    /// dropped the station, or with no position its expected departure is at or before now), every train on a past day.
    /// The card goes flat and grey with "Departed" (a cancelled one keeps "Cancelled") and its rail mark is a small solid dot.
    let isDeparted: Bool
    /// The train stands at the rider's station with its platform posted (TT-233, D114, `BoardingRule`), on Today only: the
    /// platform pill is filled and the status row says "Boarding" (no outline or tint on the card since TT-248, D125).
    let isBoarding: Bool
    /// The train you ride (TT-256, D130, Card states board 9, option A): a ride runs on this train between Schedule's two
    /// stations, on Today. The status row says "You’re on board" with the train glyph in the accent, and the card keeps its
    /// ordinary colour and size where it has left (its place and rail dot stay a departed train's).
    let isOnBoard: Bool
    /// The arrival time is amber: the train is late (D50), or on the train you ride, the ride is 1 min or more late.
    let arrivesLate: Bool

    /// The card is drawn flat, grey and pressed back (D86): it has left and you are not on it.
    var looksDeparted: Bool { isDeparted && !isOnBoard }

    /// What the status row says: "Departed" once the train has left, unless it was cancelled; "Boarding" while it stands at
    /// its platform, a late train too (its times stay amber); else the train's status.
    var shownStatus: TripStatus {
        if isDeparted, !isCancelled { return .departed }
        return isBoarding ? .boarding : status
    }

    /// Delayed: the time and arrival are amber (D50).
    var isDelayed: Bool {
        if case .delayed = status { return true }
        return false
    }

    init(
        _ departure: Departure, isNext: Bool, nextUsableBelow: Bool = false, awaitsPlatform: Bool = false,
        isDeparted: Bool = false, isBoarding: Bool = false, riding: RiddenTrain? = nil, now: Date,
        formatter: some TimeFormatting
    ) {
        id = departure.id
        self.isDeparted = isDeparted
        self.isBoarding = isBoarding
        self.awaitsPlatform = awaitsPlatform
        self.isNext = isNext
        time = formatter.time(departure.departureTime)
        // The ride's arrival only where the caller matched the ride to this train on the ride's two stations.
        let onBoard = riding != nil && departure.isUsable
        isOnBoard = onBoard
        let arrival = (onBoard ? riding?.arrival : departure.expectedArrival) ?? departure.trip.scheduledArrival
        arrivalTime = formatter.time(arrival)
        tripLength = formatter.tripLength(from: departure.departureTime, to: arrival)
        // Ring = Scheduled (D50): stale and offline read Scheduled on the card; the status row says Last reported or Offline.
        let resolved = TripStatus(departure.status, formatter: formatter)
        let shown: TripStatus = resolved.isLive ? resolved : .scheduled
        status = shown
        if onBoard {
            arrivesLate = riding?.isLate ?? false
        } else if case .delayed = shown {
            arrivesLate = true
        } else {
            arrivesLate = false
        }
        let value: String
        switch departure.trip.platform {
        case .published(let name):
            value = name
            hasPlatform = true
        case .pending:
            value = String(localized: "schedule.platform_placeholder")
            hasPlatform = false
        }
        platformValue = value
        relativeTime = isNext && hasPlatform ? formatter.relative(until: departure.departureTime, now: now) : nil
        isExpress = departure.trip.tags.contains(.express)
        isCancelled = !departure.isUsable
        note = isCancelled && nextUsableBelow ? String(localized: "schedule.next_usable_below") : nil
        let scheduled = formatter.time(departure.trip.scheduledDeparture)
        trainName = scheduled
        let lateBy = departure.expectedDeparture.map { $0.timeIntervalSince(departure.trip.scheduledDeparture) } ?? 0
        scheduledTime = !isCancelled && lateBy >= 60 && scheduled != time ? scheduled : nil
    }
}

extension TripStatus {
    /// The status for a resolved domain status (D12, D13). A train with no live status reads "Scheduled" with a ring on the
    /// card and on Trip details: On time needs live data (D50, reversing D49's green On time).
    init(_ status: TrainStatus, formatter: some TimeFormatting) {
        self = switch status {
        case .onTime: .onTime
        case .delayed(let minutes, _): .delayed(minutes: minutes)
        case .cancelled: .cancelled
        case .stopSkipped: .stopSkipped
        case .scheduled: .scheduled
        case .stale(let lastReported): .lastReported(time: formatter.time(lastReported))
        case .offline: .offline
        }
    }
}
