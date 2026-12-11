import Foundation

/// The top card of Trip details (TT-205, D93; TT-207, D96), for every train since TT-274 (D142, the Trip details canvas's
/// boards 1 to 10): the kicker, the big slot, the Platform pill at the right and one status line.
///
/// Counting down: "5:13 PM departs in" over the minutes to the expected departure. A train that does not count down (not
/// the next one, no alert window): "Departs at" over the expected clock time ("Departs tomorrow at" on another day). Late
/// by a minute or more, the scheduled time is struck before the kicker: "~~5:13 PM~~ 5:16 PM departs in", or "~~1:02 PM~~
/// departs at" over the late clock time. Boarding (TT-233, D114, `BoardingRule`): the filled pill and "Boarding now" as the
/// status line, nothing else (the accent outline and line left with TT-274, as Schedule's did with TT-248); past its time and
/// still there, the number gives way to "Departing". Once it has left: the time over a grey "Departed". Cancelled (or it
/// skips one of the route's stations): the scheduled time struck, "Cancelled" in red and "Next train 8:51 AM". Express: the
/// accent bolt after the big number while the train runs. Every time is already formatted by the one formatter (D17).
struct DepartureHero: Equatable {
    enum State: Equatable {
        /// The train runs and has not left.
        case running
        /// It has left (`BoardingRule`).
        case departed
        /// Cancelled, or a stop skipped: not usable.
        case cancelled
    }

    /// The status line under the big slot: its words and the status whose ink and dot it takes.
    struct Status: Equatable {
        let text: String
        let look: TripStatus
    }

    let state: State
    /// The kicker after any struck time: "5:13 PM departs in", "Departs at", "Departs tomorrow at", "departs at" after a
    /// struck time, the departure time alone once departed; empty when cancelled (the struck time is all of it).
    let line: String
    /// "5:13 PM": the expected departure, drawn in ink inside `line` (delay-ink while late).
    let time: String
    /// The scheduled time, struck before `line`: while the train runs a minute or more late (TT-274), and a cancelled
    /// train's time.
    let struck: String?
    /// The big slot: "12 min" ("5 h 23 min" from an hour, TT-246) while counting down, "Departing" once its time has come and
    /// it still stands at the station, else the expected clock time; "Departed", "Cancelled" or "Stop skipped".
    let number: String
    /// The number counts down; false shows the expected clock time.
    let showsCountdown: Bool
    /// "3 min late" while the train runs late (from 3 min, D12); nil otherwise.
    let late: String?
    /// "On time", "9 min late", "Boarding now", or the grey "Scheduled" without fresh live data; nil once the train has left
    /// or when it does not run.
    let status: Status?
    /// The next usable train's time today, for "Next train 8:51 AM" under a cancelled train.
    let nextTrain: String?
    /// The posted platform, "7"; nil shows the dash pill.
    let platform: String?
    /// "Platform" and the pill: today's running trains only (gone once departed, cancelled, or on another day).
    let showsPlatform: Bool
    /// The dash pulses while a platform may be posted any minute (fresh live data from a feed that posts them, D55).
    let pillPulses: Bool
    /// Boarding at the platform (TT-233, D114): the train stands at the rider's station with its platform posted. The pill
    /// filled and "Boarding now".
    let isBoarding: Bool
    /// The accent bolt after the big number: an express train (D35) that runs and has not left.
    let showsBolt: Bool

    /// The alerted train's window (TT-177): nil once the train has left.
    init?(_ live: LiveDeparture, now: Date, pillPulses: Bool, formatter: some TimeFormatting) {
        guard live.phase != .departed else { return nil }
        self.init(live.departure, now: now, showsCountdown: true, pillPulses: pillPulses, formatter: formatter)
    }

    /// Any train (TT-274). `atLine` names another day over a clock time ("Departs tomorrow at", TT-254); nil says "Departs
    /// at". `nextTrain`: the next usable train's time, said under a cancelled train.
    init(
        _ departure: Departure, now: Date, showsCountdown: Bool, pillPulses: Bool, isToday: Bool = true,
        atLine: String? = nil, nextTrain: String? = nil, formatter: some TimeFormatting
    ) {
        let phase = BoardingRule.phase(of: departure, now: now)
        let time = formatter.time(departure.departureTime)
        let scheduled = formatter.time(departure.trip.scheduledDeparture)
        // A minute or more late, by the minute shown (D17's formatter): the scheduled time is struck before the kicker.
        let runsLate = departure.departureTime.timeIntervalSince(departure.trip.scheduledDeparture) >= 60 && scheduled != time
        self.time = time
        self.pillPulses = pillPulses
        platform = if case .published(let name) = departure.trip.platform { name } else { nil }
        late = if case .delayed(let minutes, _) = departure.status {
            String(format: String(localized: "onboard.late"), TimeFormatter.duration(minutes: minutes))
        } else {
            nil
        }
        guard departure.isUsable else {
            state = .cancelled
            line = ""
            struck = scheduled
            number = TripStatus(departure.status, formatter: formatter).text
            self.showsCountdown = false
            status = nil
            self.nextTrain = nextTrain
            showsPlatform = false
            isBoarding = false
            showsBolt = false
            return
        }
        self.nextTrain = nil
        struck = runsLate ? scheduled : nil
        guard !phase.isDeparted else {
            state = .departed
            line = time
            number = String(localized: "trip.departed")
            self.showsCountdown = false
            status = nil
            showsPlatform = false
            isBoarding = false
            showsBolt = false
            return
        }
        state = .running
        let untilDeparture = departure.departureTime.timeIntervalSince(now)
        let isBoarding = phase == .boarding
        // Its time has come and it has not left, so a position places it at the station: no clock time is left to show
        // and no minute to count, on any train.
        let isDeparting = untilDeparture <= 0
        let counts = showsCountdown || isDeparting
        if counts {
            line = String(format: String(localized: "depart.line"), time)
        } else if runsLate {
            line = String(localized: "depart.atLine.after")
        } else {
            line = atLine ?? String(localized: "depart.atLine")
        }
        if isDeparting {
            number = String(localized: "schedule.departing")
        } else if counts {
            number = TimeFormatter.duration(minutes: max(1, Int(untilDeparture / 60)))
        } else {
            number = time
        }
        self.showsCountdown = counts
        self.isBoarding = isBoarding
        if isBoarding {
            status = Status(text: String(localized: "trip.boarding_now"), look: .boarding)
        } else if let late, case .delayed(let minutes, _) = departure.status {
            status = Status(text: late, look: .delayed(minutes: minutes))
        } else {
            // Ring = Scheduled (D50), as on the train's card: without fresh live data the grey "Scheduled".
            let resolved = TripStatus(departure.status, formatter: formatter)
            let look: TripStatus = resolved.isLive ? resolved : .scheduled
            status = Status(text: look.text, look: look)
        }
        showsPlatform = isToday
        showsBolt = departure.trip.tags.contains(.express)
    }

    /// The minutes while counting down ("Departing" past its time); nil when the number is a clock time.
    var countdown: String? { state == .running && showsCountdown ? number : nil }

    /// Late by 3 min or more (D12): "3 min late" is the status line.
    var isLate: Bool { late != nil }

    /// The scheduled time is struck: late by a minute or more, or cancelled.
    var runsLate: Bool { struck != nil && state != .cancelled }
}
