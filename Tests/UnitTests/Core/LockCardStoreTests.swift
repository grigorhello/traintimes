import XCTest
@testable import TrainTimes

/// Settings › Lock Screen card's store (TT-264, D136): on by default, only the rider's "off" is stored.
@MainActor
final class LockCardStoreTests: XCTestCase {
    func testOnByDefaultAndOnlyTheOffIsStored() {
        let defaults = UserDefaults.ephemeral()
        let store = LockCardStore(defaults: defaults)
        XCTAssertFalse(store.isOff)
        XCTAssertNil(defaults.object(forKey: LockCardStore.offKey))

        store.isOff = true
        XCTAssertEqual(defaults.object(forKey: LockCardStore.offKey) as? Bool, true)
        XCTAssertTrue(LockCardStore(defaults: defaults).isOff, "read again at the next launch")

        store.isOff = false
        XCTAssertNil(defaults.object(forKey: LockCardStore.offKey), "on again removes the off")
        XCTAssertFalse(LockCardStore(defaults: defaults).isOff)
    }

    /// Fixture runs, previews and the unit test host keep it in memory.
    func testWithNoDefaultsItLivesInMemory() {
        let store = LockCardStore(defaults: nil)
        store.isOff = true
        XCTAssertTrue(store.isOff)
        XCTAssertFalse(LockCardStore(defaults: nil).isOff)
    }
}
