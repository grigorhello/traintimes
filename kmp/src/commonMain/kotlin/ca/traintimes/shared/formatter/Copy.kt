package ca.traintimes.shared.formatter

/**
 * The words the shared code writes itself, by their `Localizable.strings` key and exactly as
 * `design/handoff/Localizable.strings` has them (a test checks), so a time, a wait or a duration reads the same on both
 * phones. The app is English only (D19); its other strings live in the Android app's resources (TT-298).
 */
object Copy {
    val templates: Map<String, String> = mapOf(
        "duration.minutes" to "%d min",
        "duration.hours" to "%d h",
        "duration.hours_minutes" to "%1\$d h %2\$d min",
        "duration.days" to "%d d",
        "duration.days_hours" to "%1\$d d %2\$d h",
        "schedule.departing" to "Departing",
        "depart.fromLine" to "%1\$@ from %2\$@",
        "depart.ask.line" to "%@ departed",
        "depart.platformLabel" to "Platform",
        "depart.boardingLabel" to "Boarding",
        "onboard.late" to "%@ late",
        "onboard.now" to "Now",
        "onboard.yourStopIn" to "%@ in",
        "onboard.isNext" to "%@ is next",
        "onboard.arrivingAt" to "Arriving at %@",
        "onboard.thisIs" to "This is %@",
        "onboard.youreOnThe" to "You’re on the %@",
        "trip.title" to "%@ train",
        "depart.arrivesLabel" to "Arrives",
        "refund.strip.title" to "Arrived %@ late",
        "refund.strip.line" to "GO may refund your %1\$@ trip %2\$@.",
        "refund.day.today" to "today",
        "refund.day.yesterday" to "yesterday",
        "refund.day.on" to "on %@",
        "refund.sheet.lead" to "GO may refund a trip that arrives %@ or more late. You have to ask for it.",
        "refund.sheet.route" to "%1\$@ to %2\$@",
        "refund.sheet.late" to "%@ late",
        "refund.sheet.small_print" to "GO decides each claim. Weather delays and some passes don’t count. GO can take 3 days to list a trip. Claim by %@.",
        "refund.copy.train_line" to "GO train, %@",
        "refund.copy.train" to "GO train",
        "refund.copy.day" to "%1\$@, %2\$d",
        "refund.copy.route" to "%1\$@ to %2\$@",
        "refund.copy.scheduled" to "Scheduled %1\$@ to %2\$@",
        "refund.copy.arrived" to "Arrived %1\$@, %2\$@ late",
        "live.updated" to "Updated %@",
        "schedule.in_wait" to "in %@",
        "schedule.updated_just_now" to "Updated just now",
        "schedule.updated_ago" to "Updated %@ ago",
        "schedule.trip_length" to "%@ ride",
        "schedule.no_trains_gap" to "No trains for %1\$@ · next %2\$@",
        "alert.days.every_day" to "Every day",
        "alert.days.range" to "%@ to %@",
        "alert.days.pair" to "%1\$@ and %2\$@",
        "alerts.days.every" to "Every %@",
        "alerts.days.count" to "%d days",
        "alerts.days.once" to "Once",
        "widget.not_loaded.title" to "Open Train Times once",
        "widget.not_loaded.body" to "to load the timetable.",
        "widget.no_route.title" to "Choose your route",
        "widget.no_route.body" to "in Train Times.",
        "widget.out_of_date.title" to "Timetable out of date",
        "widget.out_of_date.body" to "Open Train Times to update it.",
        "widget.none_tonight.title" to "No more trains tonight",
        "widget.none_today.title" to "No more trains today",
        "widget.first_train" to "First train %@",
        "widget.first_train_tomorrow" to "First train tomorrow %1\$@, arrives\u00A0%2\$@",
        "widget.first_train_arrives" to "First train %1\$@, arrives\u00A0%2\$@",
        "widget.no_trains.title" to "No trains today",
        "widget.no_trains.body" to "Next %@",
        "widget.now" to "now",
        "widget.when.today" to "Today",
        "widget.when.tomorrow" to "Tomorrow",
        "widget.when.date" to "%1\$@ %2\$d",
        "widget.lock.in" to "in %@",
        "widget.large.more" to "+%d more",
        "widget.large.more_detail" to "%1\$@, %2\$@",
        "share.before" to "I’m taking the %1\$@ from %2\$@. Arriving at %3\$@ at %4\$@.",
        "share.on_train" to "I’m on the %1\$@ train. Arriving at %2\$@ at %3\$@.",
        "wrong.title" to "Wrong train?",
        "wrong.why.away" to "Going away from %@",
        "wrong.why.skips" to "Doesn’t stop at %@",
        "wrong.next" to "Next stop %1\$@ · %2\$@",
        "wrong.next.station" to "Next station %@",
        "wrong.trains" to "Trains from %@",
        "wrong.notif.body" to "%1\$@. Next stop %2\$@, %3\$@.",
        "wrong.notif.body.station" to "%1\$@. Next station %2\$@.",
    )

    /** The key's words with [arguments] in place of `%@`, `%d` and their numbered forms (`%1$@`). */
    fun text(key: String, vararg arguments: Any): String =
        format(templates[key] ?: error("No copy for $key"), arguments.toList())

    /** Fills a `Localizable.strings` template: `%@` and `%d` take the next argument, `%2$@` the second, `%%` is "%". */
    fun format(template: String, arguments: List<Any>): String {
        val result = StringBuilder()
        var next = 0
        var index = 0
        while (index < template.length) {
            val char = template[index]
            if (char != '%' || index + 1 >= template.length) {
                result.append(char)
                index += 1
                continue
            }
            if (template[index + 1] == '%') {
                result.append('%')
                index += 2
                continue
            }
            var cursor = index + 1
            var position: Int? = null
            val digits = template.drop(cursor).takeWhile { it.isDigit() }
            if (digits.isNotEmpty() && template.getOrNull(cursor + digits.length) == '$') {
                position = digits.toInt() - 1
                cursor += digits.length + 1
            }
            val specifier = template.getOrNull(cursor)
            if (specifier != '@' && specifier != 'd') {
                result.append(char)
                index += 1
                continue
            }
            val argument = arguments[position ?: next++]
            result.append(argument.toString())
            index = cursor + 1
        }
        return result.toString()
    }
}
