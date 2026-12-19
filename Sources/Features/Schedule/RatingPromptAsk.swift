import StoreKit
import SwiftUI

extension RatingPrompt {
    /// The app's: on device and asking by itself, except in fixture runs, previews and the unit test host, where it keeps
    /// nothing and asks only when Settings › Testing forces it.
    static func app(environment: [String: String] = ProcessInfo.processInfo.environment) -> RatingPrompt {
        let fixture = ScheduleDependencies.isFixtureRun(environment)
        return RatingPrompt(defaults: fixture ? nil : .standard, version: AppInfo.main.version, asksByItself: !fixture)
    }
}

extension EnvironmentValues {
    /// The app's rating prompt (TT-287, D153), from `RootView`; nil asks for nothing.
    @Entry var ratingPrompt: RatingPrompt? = nil
}

extension View {
    /// Asks iOS for its rating prompt when Schedule has been at rest for 2 s (TT-287, D153): `rest` still (no sheet, picker,
    /// capsule, question or strip, the splash gone) and not `busy`, at a good moment by `RatingRule`. A change to either,
    /// a touch among them, starts the wait again. `waiting` is true while the wait runs, so Schedule counts drags.
    func asksForRating(
        rest: FeedbackNudge.Stillness, busy: Bool, waiting: Binding<Bool>, screen: @escaping @MainActor () -> RatingScreen
    ) -> some View {
        modifier(RatingAsk(rest: rest, busy: busy, waiting: waiting, screen: screen))
    }
}

private struct RatingAsk: ViewModifier {
    let rest: FeedbackNudge.Stillness
    let busy: Bool
    @Binding var waiting: Bool
    let screen: @MainActor () -> RatingScreen
    @Environment(\.ratingPrompt) private var rating
    /// iOS's own prompt: nothing of ours is drawn before it, and it plays no haptic of ours (D147).
    @Environment(\.requestReview) private var requestReview

    private struct Wait: Equatable {
        let rest: FeedbackNudge.Stillness
        let busy: Bool
    }

    func body(content: Content) -> some View {
        content.task(id: Wait(rest: rest, busy: busy)) {
            guard rest.isStill, !busy, let rating, rating.mayAsk else { return }
            waiting = true
            defer { waiting = false }
            try? await Task.sleep(for: .seconds(RatingRule.rest))
            guard !Task.isCancelled, rating.ask(screen()) != nil else { return }
            requestReview()
        }
    }
}

/// Feedback that reached the alert server holds the rating prompt back for 14 days (TT-287, D153): `RootView` wraps the
/// sheets' sender in it.
struct RatingNotingFeedbackSender: FeedbackSending {
    let base: any FeedbackSending
    let rating: RatingPrompt

    func send(_ message: FeedbackMessage) async throws {
        try await base.send(message)
        await rating.feedbackSent()
    }
}
