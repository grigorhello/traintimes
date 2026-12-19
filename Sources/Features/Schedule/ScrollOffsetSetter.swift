import SwiftUI
import UIKit

/// One ask to move the timeline: each ask has a new `token`, so the setter acts once per ask however often the view updates.
/// A request (`corrects` false) moves to the place, gliding when `animated`; a correction (the repeats and the settle after a
/// request, D49, D52) only steers the request it follows and never glides itself (TT-293, D156).
struct ScrollOrder: Equatable {
    var token = 0
    var animated = false
    var corrects = false
}

/// Moves the vertical scroll view it sits in to an offset, straight on the `UIScrollView` (TT-159, D52). `ScrollViewProxy.scrollTo`
/// stayed at the top of a timeline as long as a real day's (opening at 5:24 AM at 5:47 PM, on CI and on a device), so Now is
/// placed by setting the offset itself. Put it in the scroll view's content, as a background.
///
/// One glide per request (TT-293, D156): a move closer than 1 pt is not made; a correction that comes while the request's
/// glide runs waits for it to end and then moves the last points without animation, so the glide is never started again
/// halfway (UIKit restarts a glide from where it is with a fresh curve, which read as two scrolls breaking each other).
struct ScrollOffsetSetter: UIViewRepresentable {
    /// Points of content to scroll past, from the top of the timeline; 0 shows its start. Read when the move happens, so
    /// it is the layout of that moment.
    let offset: CGFloat
    let order: ScrollOrder
    /// Where the timeline stands, for the view model (a turn's old cards are drawn from there); nil reports nothing.
    var place: TimelinePlace?
    /// Counts the moves for Settings › Testing › Last open; nil counts nothing.
    var meter: ScheduleOpenMeter?

    func makeUIView(context: Context) -> UIView {
        let view = UIView()
        view.isUserInteractionEnabled = false
        view.backgroundColor = .clear
        return view
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    func updateUIView(_ view: UIView, context: Context) {
        let coordinator = context.coordinator
        coordinator.offset = offset
        coordinator.meter = meter
        if let place, place.scrollView == nil {
            // In the scroll view only once it is in the window, a turn later.
            Task { @MainActor [weak view] in place.scrollView = view?.enclosingScrollView }
        }
        guard order.token != coordinator.token else { return }
        coordinator.token = order.token
        guard order.token > 0 else { return }
        let order = order
        Task { @MainActor [weak view] in
            guard let view else { return }
            coordinator.carryOut(order, from: view)
        }
    }

    @MainActor
    final class Coordinator {
        var offset: CGFloat = 0
        var token = 0
        var meter: ScheduleOpenMeter?
        /// The request's glide is running.
        private var glide: Task<Void, Never>?
        /// A correction came during the glide: it is made once the glide has ended.
        private var correctionWaits = false

        /// A glide that has not reached its place by then is over (UIKit's own takes about 0.3 s).
        static let glideLimit: TimeInterval = 1.0

        func carryOut(_ order: ScrollOrder, from view: UIView) {
            guard let scrollView = view.enclosingScrollView else { return }
            if order.corrects {
                guard glide == nil else {
                    correctionWaits = true
                    return
                }
                move(scrollView, animated: false)
                return
            }
            glide?.cancel()
            glide = nil
            correctionWaits = false
            guard let target = move(scrollView, animated: order.animated), order.animated else { return }
            follow(scrollView, to: target)
        }

        /// The content's top sits at `-adjustedContentInset.top`, under the header; `offset` points further down puts that
        /// point of the timeline at the top of the visible area, and the end of the content stops it. Returns where it went,
        /// nil when the timeline was already there.
        @discardableResult
        private func move(_ scrollView: UIScrollView, animated: Bool) -> CGFloat? {
            let inset = scrollView.adjustedContentInset
            let top = -inset.top
            let bottom = max(top, scrollView.contentSize.height - scrollView.bounds.height + inset.bottom)
            let y = min(max(top, top + offset), bottom)
            guard abs(scrollView.contentOffset.y - y) >= 1 else { return nil }
            scrollView.setContentOffset(CGPoint(x: scrollView.contentOffset.x, y: y), animated: animated)
            meter?.scrolled(animated: animated)
            return y
        }

        /// Watches the glide each frame until it has arrived, the rider has taken the timeline or `glideLimit` has passed;
        /// then a correction that waited moves the last points, unless the rider holds the timeline.
        private func follow(_ scrollView: UIScrollView, to target: CGFloat) {
            let started = Date()
            let limit = Self.glideLimit
            glide = Task { @MainActor [weak self, weak scrollView] in
                while !Task.isCancelled {
                    try? await Task.sleep(for: .milliseconds(16))
                    guard let scrollView else { return }
                    let arrived = abs(scrollView.contentOffset.y - target) < 0.5
                    if arrived || scrollView.isTracking || Date().timeIntervalSince(started) > limit { break }
                }
                guard !Task.isCancelled, let self else { return }
                self.glide = nil
                guard self.correctionWaits, let scrollView else { return }
                self.correctionWaits = false
                guard !scrollView.isTracking, !scrollView.isDecelerating else { return }
                self.move(scrollView, animated: false)
            }
        }
    }
}

/// Where the timeline stands now, read from its scroll view (TT-293, D156): a route turning by itself draws the old cards
/// as they stood on screen, wherever the rider had scrolled. Nil before the timeline is on screen (and in unit tests).
@MainActor
final class TimelinePlace {
    fileprivate(set) weak var scrollView: UIScrollView?

    /// Points of the timeline scrolled past at the top of the visible area.
    var offset: CGFloat? {
        scrollView.map { $0.contentOffset.y + $0.adjustedContentInset.top }
    }
}

private extension UIView {
    var enclosingScrollView: UIScrollView? {
        var current = superview
        while let view = current {
            if let scrollView = view as? UIScrollView { return scrollView }
            current = view.superview
        }
        return nil
    }
}
