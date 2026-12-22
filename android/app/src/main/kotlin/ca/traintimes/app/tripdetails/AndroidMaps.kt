package ca.traintimes.app.tripdetails

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import ca.traintimes.shared.models.GeoPoint

/**
 * Directions on Android (D164 (f), D168): the station's place as a `geo:` link, which opens the rider's default maps app
 * (or Android's own chooser when none is set), so there is no question of which app. A phone with no maps app gets
 * Google Maps' web directions by transit instead.
 */
class AndroidMaps(private val context: Context) : MapsOpening {
    override fun openDirections(name: String, place: GeoPoint) {
        val at = "${place.latitude},${place.longitude}"
        val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$at(${Uri.encode(name)})")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(geo)
        } catch (_: ActivityNotFoundException) {
            val web = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$at&travelmode=transit")
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, web).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: ActivityNotFoundException) {
                // No maps app and no browser: nothing on this phone can show the way.
            }
        }
    }
}
