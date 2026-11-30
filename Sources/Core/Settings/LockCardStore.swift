import Foundation
import Observation

/// Settings › Lock Screen card (TT-264, D136): the rider's switch for the Live Activity, the alerted train's countdown and
/// the ride on the Lock Screen and in the Dynamic Island. On by default: only the rider's "off" is stored, as Ride starts
/// by itself's is. `RideLiveActivity` reads it on each pass (no card starts, one that runs ends at the tap), and the alert
/// rules send it with the registration, so the alert server sends this phone no push-to-start and follows no card for it.
/// Fixture runs, previews and the unit test host keep it in memory (`defaults: nil`).
@Observable @MainActor
final class LockCardStore {
    static let offKey = "lockCard.off"

    /// The rider turned the card off. Read once at launch, written on each change.
    var isOff: Bool {
        didSet {
            guard isOff != oldValue else { return }
            if isOff {
                defaults?.set(true, forKey: Self.offKey)
            } else {
                defaults?.removeObject(forKey: Self.offKey)
            }
        }
    }

    @ObservationIgnored private let defaults: UserDefaults?

    init(defaults: UserDefaults?) {
        self.defaults = defaults
        isOff = defaults?.bool(forKey: Self.offKey) ?? false
    }
}
