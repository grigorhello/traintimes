package ca.traintimes.app.analytics

import android.content.Context
import android.os.Build
import ca.traintimes.app.BuildConfig
import com.posthog.PersonProfiles
import com.posthog.PostHog
import com.posthog.android.PostHogAndroid
import com.posthog.android.PostHogAndroidConfig

/**
 * Product analytics through PostHog Cloud (the iPhone's `PostHogAnalytics`, D92), in the iPhone's project: anonymous
 * events only, no identify, no person profiles, no session replay, no autocapture and no automatic screen views
 * (screens are named by [Analytics.screen]). The SDK's lifecycle events stay on. Every event carries `platform: android`
 * and `channel`: `play` when Google Play installed the app, `sideload` otherwise (TT-302). Release builds only: debug
 * builds, previews and tests send nothing.
 */
class PostHogAnalytics private constructor() : AnalyticsTracking {
    override fun track(event: AnalyticsEvent) {
        PostHog.capture(event = event.name, properties = event.properties)
    }

    override fun screen(screen: AnalyticsScreen) {
        PostHog.screen(screenTitle = screen.id)
    }

    companion object {
        /** The tracker for this launch, or null when this build sends no analytics. */
        fun start(context: Context, token: String = BuildConfig.POSTHOG_TOKEN): PostHogAnalytics? {
            if (token.isBlank()) return null
            val config = PostHogAndroidConfig(token).apply {
                captureApplicationLifecycleEvents = true
                captureDeepLinks = false
                captureScreenViews = false
                sessionReplay = false
                personProfiles = PersonProfiles.NEVER
                // Never hand PostHog the Firebase push token or the notifications a rider opens: the events stay
                // unlinked to any other company's id (privacy page; TT-308).
                capturePushNotificationSubscriptions = false
                capturePushNotificationOpened = false
                // Feature flags come with A/B tests (TT-211).
                preloadFeatureFlags = false
                sendFeatureFlagEvent = false
            }
            PostHogAndroid.setup(context.applicationContext, config)
            PostHog.register("platform", "android")
            PostHog.register("channel", channel(context))
            return PostHogAnalytics()
        }

        private fun channel(context: Context): String {
            val installer = runCatching {
                if (Build.VERSION.SDK_INT >= 30) {
                    context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.getInstallerPackageName(context.packageName)
                }
            }.getOrNull()
            return if (installer == "com.android.vending") "play" else "sideload"
        }
    }
}
