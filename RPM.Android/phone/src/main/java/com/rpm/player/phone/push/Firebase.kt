package com.rpm.player.phone.push

import android.content.Context
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailabilityLight
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.rpm.player.phone.BuildConfig

/**
 * The Firebase project that carries rpm's pushes to Android phones. Its three values come from Gradle properties
 * (`phone/build.gradle.kts`) and not from a file in the repo, so a build from source has none and receives no pushes.
 */
object Firebase {
    /** Starts Firebase. False when this phone cannot receive pushes: the build has no values, or the phone has no Google
     *  Play services, which receive them. */
    fun begin(context: Context): Boolean {
        val values = listOf(BuildConfig.FIREBASE_PROJECT, BuildConfig.FIREBASE_APP, BuildConfig.FIREBASE_KEY)
        if (values.any { it.isEmpty() } || !receives(context)) return false
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setProjectId(BuildConfig.FIREBASE_PROJECT)
                    .setApplicationId(BuildConfig.FIREBASE_APP)
                    .setApiKey(BuildConfig.FIREBASE_KEY)
                    .build(),
            )
        }
        return true
    }

    /** Play services that are being updated, or are too old, are there: a token then comes later. */
    private fun receives(context: Context): Boolean = when (GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(context)) {
        ConnectionResult.SERVICE_MISSING, ConnectionResult.SERVICE_INVALID, ConnectionResult.SERVICE_DISABLED -> false
        else -> true
    }
}
