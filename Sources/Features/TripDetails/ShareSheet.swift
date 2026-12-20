import UIKit

/// iOS's own share sheet (TT-291, D160) with a shared train's words and link, over whatever is in front (Trip details is a
/// sheet itself). SwiftUI's `ShareLink` is not a `Button(feel:)` (D147) and says nothing of what the rider did, and
/// `train_shared` goes only when the sheet reports the train was sent.
@MainActor
enum ShareSheet {
    static func present(text: String, url: URL, onFinish: @escaping @MainActor @Sendable (Bool) -> Void) {
        guard let scene = UIApplication.shared.connectedScenes
            .compactMap({ $0 as? UIWindowScene })
            .first(where: { $0.activationState == .foregroundActive }),
            var top = scene.keyWindow?.rootViewController
        else { return }
        while let presented = top.presentedViewController, !presented.isBeingDismissed { top = presented }
        let controller = UIActivityViewController(activityItems: [text, url], applicationActivities: nil)
        controller.completionWithItemsHandler = { _, completed, _, _ in
            MainActor.assumeIsolated { onFinish(completed) }
        }
        top.present(controller, animated: true)
    }
}
