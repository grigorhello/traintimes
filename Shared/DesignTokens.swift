import SwiftUI

// Train Times design tokens. Colours live in Colors.xcassets (light and dark); everything else is here.
// Source of truth: the design canvas (Component sheet) and "Train Times v1 — Screen Requirements", section Visual tokens.

enum TTColor {
    static let canvas = Color("Canvas")
    static let surface = Color("Surface")
    static let surfaceRaised = Color("SurfaceRaised")
    static let hairline = Color("Hairline")
    static let controlBorder = Color("ControlBorder")
    static let ink = Color("Ink")
    static let inkSecondary = Color("InkSecondary")
    static let inkTertiary = Color("InkTertiary")
    static let accent = Color("Accent")
    static let accentPressed = Color("AccentPressed")
    static let onAccent = Color("OnAccent")
    static let accentSoft = Color("AccentSoft")
    static let ontimeInk = Color("OntimeInk")      // green, the accent: "On time" reads as good news (TT-156, D49)
    static let ontimeFill = Color("OntimeFill")
    static let delayInk = Color("DelayInk")
    static let delayFill = Color("DelayFill")
    static let cancelInk = Color("CancelInk")
    static let cancelFill = Color("CancelFill")
    static let scheduledInk = Color("ScheduledInk")
    static let scheduledFill = Color("ScheduledFill")
    /// The frosted tint over the timetable while the station picker is open (TT-161, D54): #E2E6EE at 62 % in light,
    /// #0C111B at 40 % in dark, over `.regularMaterial`.
    static let veil = Color("Veil")
    /// The dim under the first turn's sheet (TT-265, D135), with the route card kept bright above it: #111827 at 32 % in
    /// light, black at 56 % in dark, the canvas's theme scrim.
    static let scrim = Color("Scrim")
    /// The alert capsule's glass (TT-191, D71), denser than the tab bar's: white at 88 % in light, #283040 at 86 % in dark.
    static let capsuleGlass = Color("CapsuleGlass")
    /// The capsule's action pill: ink at 7 % in light, white at 13 % in dark.
    static let capsulePill = Color("CapsulePill")
    /// A day tile that is off inside the capsule: ink at 6 % in light, white at 10 % in dark.
    static let capsuleTile = Color("CapsuleTile")
    /// The weather glyphs' colours (TT-226): only the sun, moon, drops and flakes carry colour; clouds and wind are grey.
    /// The weather tile itself never takes a colour (green, amber and red keep their meaning).
    static let weatherSun = Color("WeatherSun")
    static let weatherCloud = Color("WeatherCloud")
    static let weatherRain = Color("WeatherRain")
    static let weatherSnow = Color("WeatherSnow")
    static let weatherMoon = Color("WeatherMoon")
}

enum TTSpace {
    static let s1: CGFloat = 4, s2: CGFloat = 8, s3: CGFloat = 12, s4: CGFloat = 16
    static let s5: CGFloat = 20, s6: CGFloat = 24, s8: CGFloat = 32, s12: CGFloat = 48
}

enum TTRadius {
    static let sm: CGFloat = 8, md: CGFloat = 12, lg: CGFloat = 18, xl: CGFloat = 26, sheet: CGFloat = 28
    static let question: CGFloat = 22       // train detection's question card on Schedule (TT-175)
}

enum TTSize {
    static let targetMin: CGFloat = 44      // every tappable thing
    static let iconMD: CGFloat = 22, iconSM: CGFloat = 15
    /// SF Symbol size in `IconButton` (gear, swap, star, bell, close). The canvas draws its glyphs inside the 22 pt
    /// icon-md box; an SF Symbol at 18 pt matches their drawn size in the frames (TT-116).
    static let iconButtonGlyph: CGFloat = 18
    static let rowMin: CGFloat = 76
    static let appMark: CGFloat = 76        // app mark on Settings › About (TT-168)
}

/// Text styles at the default (Large) Dynamic Type sizes. Fixed sizes, no Dynamic Type scaling (D23, D45).
enum TTFont {
    static let timeLead   = Font.system(size: 34, weight: .semibold, design: .default)   // next train's time
    static let timeRow    = Font.system(size: 32, weight: .semibold)                      // other trains' time
    static let timeArrival = Font.system(size: 17, weight: .semibold)                     // arrival times; also on timeline cards (D50)
    static let largeTitle = Font.system(size: 34, weight: .semibold)
    static let route      = Font.system(size: 22, weight: .semibold)                      // "Oakville to Union"
    static let navTitle   = Font.system(size: 17, weight: .semibold)
    static let headline   = Font.system(size: 17, weight: .semibold)
    static let body       = Font.system(size: 17, weight: .regular)
    static let subhead    = Font.system(size: 15, weight: .regular)
    static let footnote   = Font.system(size: 13, weight: .regular)
    static let badge      = Font.system(size: 13, weight: .semibold)
    static let badgeLarge = Font.system(size: 15, weight: .semibold)                          // status line on a timeline card (D50)
    static let lineName   = Font.system(size: 26, weight: .bold)                              // the line above the route card
    static let appTitle   = Font.system(size: 26, weight: .bold)                              // "Train Times" on Settings › About (TT-168)
    static let lineCode   = Font.system(size: 13, weight: .bold)                              // the code in the line tile
    static let lineCodeSmall = Font.system(size: 10, weight: .bold)                           // the code in the picker's 26 pt line tile (D54)
    static let recentRoute = Font.system(size: 15, weight: .semibold)                         // origin and destination in the picker's Recent rows (D54)
    static let rideMinutes = Font.system(size: 64, weight: .bold)                             // the minutes to your stop on the ride screen (TT-204, D87)
    static let rideKicker = Font.system(size: 26, weight: .semibold)                          // "Clarkson in" over them
    static let rideWish = Font.system(size: 32, weight: .bold)                                // the arrival wish in "Now"'s place (TT-223, D103)
    static let rideStatus = Font.system(size: 17, weight: .medium)                            // "5 min late" under them, the page's status line (TT-277, D145)
    static let question   = Font.system(size: 20, weight: .bold)                              // "On the train to Clarkson?" (TT-175, TT-205)
    static let wrongTitle = Font.system(size: 26, weight: .bold)                              // "Wrong train?" on the ride screen (TT-250, D127)
    static let stripMinutes = Font.system(size: 22, weight: .bold)                            // the minutes on Schedule's ride strip (TT-205)
    static let departLine = Font.system(size: 22, weight: .semibold)                          // "5:13 PM departs in" over the minutes (TT-205)
    static let tripDisplay = Font.system(size: 56, weight: .bold)                             // Trip details' top card: "11 min", "1:02 PM" (TT-274, D142)
    static let caption = Font.system(size: 13, weight: .medium)                               // Trip details' fact lines, "26 min ride", "Platform"
    static let dayMark = Font.system(size: 10, weight: .bold)                                 // the 19 pt day circles on the My trains button
    static let lineCodeTiny = Font.system(size: 9, weight: .bold)                             // the code in the Next train widget's 20 pt tile (TT-183)
    // The Home Screen widgets (TT-183; Departures as two rows, TT-257, D131).
    static let widgetTime = Font.system(size: 28, weight: .bold)                              // Departures: the departure time
    static let widgetLabel = Font.system(size: 15, weight: .medium)                           // Departures: message text
    static let widgetStrong = Font.system(size: 15, weight: .semibold)                        // Departures: the route, the minutes
    static let widgetTitle = Font.system(size: 28, weight: .semibold)                         // Departures: a message's first line
    static let widgetRowArrival = Font.system(size: 20, weight: .medium)                      // Departures' rows: the arrival time (TT-257)
    static let widgetLargeTitle = Font.system(size: 15, weight: .bold)                        // the large: "My trains" (TT-258, D132)
    static let widgetRouteMarks = Font.system(size: 13, weight: .semibold)                    // the large: a route's names between its marks
    static let widgetRouteTime = Font.system(size: 24, weight: .bold)                         // the large: a route's departure times
    static let widgetDays = Font.system(size: 13, weight: .medium)                            // the large: a saved train's days, "Lakeshore East, Sat"
    static let widgetPeriod = Font.system(size: 19, weight: .semibold)                        // Next train: "AM" beside the 34 pt time
    static let widgetCountdown = Font.system(size: 16, weight: .semibold)                     // Next train: "in 11 min"
    static let widgetDay = Font.system(size: 16, weight: .regular)                            // Next train: "Monday" in the countdown's place (TT-257)
    static let widgetTo = Font.system(size: 14, weight: .regular)                             // Next train: "to"
    static let widgetStation = Font.system(size: 14, weight: .semibold)                       // Next train: "Union"
    static let widgetFooterTime = Font.system(size: 13, weight: .semibold)                    // Next train: the footer's and a message's time
    static let widgetYourTrain = Font.system(size: 12, weight: .semibold)                     // Next train: "Your train"
    // Next train on the Lock Screen (TT-184). iOS draws it in one tint, so these go with the primary and secondary styles.
    static let lockTime = Font.system(size: 22, weight: .bold)                                // rectangular: the time, "No trains"
    static let lockPeriod = Font.system(size: 14, weight: .semibold)                          // rectangular: "AM", "tonight"
    static let lockNumber = Font.system(size: 24, weight: .bold)                              // circular: the minutes, "now"
    static let lockUnit = Font.system(size: 11, weight: .semibold)                            // circular: "min", the time under "now"
    static let weatherTemperature = Font.system(size: 48, weight: .semibold)                  // the weather sheet's temperature (TT-226)
    static let introTitle = Font.system(size: 30, weight: .bold)                              // a feature's page: "Nearest station first" (TT-262, D134)
    static let introHeadline = Font.system(size: 21, weight: .bold)                           // a step's headline, "The route turns itself"
    static let introDetail = Font.system(size: 16, weight: .regular)                          // the line under it
    static let introBadge = Font.system(size: 12, weight: .semibold)                          // the "On" badge beside the name
    static let introClock = Font.system(size: 52, weight: .light)                             // the Lock Screen's clock in a scene
    static let introSheetTitle = Font.system(size: 22, weight: .bold)                         // the first turn's sheet: "Nearest station first" (TT-265, D135)
    static let introPill = Font.system(size: 15, weight: .bold)                               // a station's pill on its stage, "Union closest"
    static let introCardName = Font.system(size: 18, weight: .semibold)                       // a name on the stage's route card
    static let autoMark = Font.system(size: 7.5, weight: .heavy)                              // "AUTO" under the swap button's arrows
    static let filmName = Font.system(size: 16, weight: .semibold)                            // the film's feature name on Settings
    static let footName = Font.system(size: 15, weight: .semibold)                            // "Train Times" in Settings' foot
    static let introMini = Font.system(size: 11, weight: .semibold)                           // the small widget's words in the Widgets scene (TT-263)
    static let refundCoin = Font.system(size: 14, weight: .heavy)                             // the "$" in the money back strip's coin (TT-289, D155)
    // Times use monospaced digits: .monospacedDigit() on every time label.
}

/// Timeline geometry (Schedule screen). See requirements doc, Schedule screen (timeline).
enum TTTimeline {
    static let pointsPerMinute: CGFloat = 7          // 6 on compact phones (375 pt wide)
    static let pointsPerMinuteCompact: CGFloat = 6
    static let gridlineEveryMinutes = 15
    static let minCardGap: CGFloat = 16              // cards never touch; zoom the segment locally if they would
    static let connectorLength: CGFloat = 14         // marker to card
    static let foldAfterMinutes = 30                 // gaps longer than this fold to a dashed 30-min segment
    static let pillLabelHideDistance: CGFloat = 22   // gridline label hides within this distance of the Now label
    static let leftInset: CGFloat = 12
    static let labelWidth: CGFloat = 40              // the gridline time column (40 pt after the 12 pt inset)
    static let nowOffsetFromTopMinutes = 5           // initial scroll puts Now about 5 min (35 pt) below the top edge
    static let foregroundRefreshSeconds: TimeInterval = 30
    static let departedLift: CGFloat = 88            // a departed card on Today sits this far above its timetable place (D86)
    static let departedRailLift: CGFloat = 30        // its dot and connector, level with its bottom row ("Departed")
    static let departedScale: CGFloat = 0.96         // a departed card, pressed back
}
