package com.rpm.player.core.push

/** What Android says about notifications of the Feed for this app. */
enum class PushAuthorization {
    /** Not allowed, and the system can still show its prompt. */
    CanAsk,
    Allowed,

    /** Not allowed, and only the system settings can change it. */
    Denied;

    companion object {
        /**
         * Android has no answer "not asked yet", so it is worked out here.
         *
         * @param app the app may show notifications.
         * @param channel the Feed's channel is not turned off.
         * @param hasPrompt this Android has a prompt for notifications (13 and later).
         * @param refusedOnce the person refused the prompt once, and Android would show it again
         * (`shouldShowRequestPermissionRationale`). It is false both before the first prompt and after the last one.
         * @param prompted rpm has asked for this switch before. It tells those two apart. Without it a phone that
         * shows no prompt any more would read [CanAsk] for ever, and the switch would do nothing.
         */
        fun of(app: Boolean, channel: Boolean, hasPrompt: Boolean, refusedOnce: Boolean, prompted: Boolean): PushAuthorization = when {
            app && channel -> Allowed
            // The prompt allows the app and not a channel.
            app || !hasPrompt -> Denied
            refusedOnce || !prompted -> CanAsk
            else -> Denied
        }
    }
}

/**
 * Everything the push rules read, taken together at one moment.
 *
 * @property switchOnFor the account that turned the switch on, on this phone. Null when the switch is off.
 * @property signedIn the account signed in now. Null when nobody is signed in.
 * @property token the device token Firebase gave this run of the app. Null until it arrives.
 * @property sent the token the server was last told about, kept on the phone. Null when there is none.
 */
data class PushFacts(
    val switchOnFor: String?,
    val signedIn: String?,
    val authorization: PushAuthorization,
    val token: String?,
    val sent: String?,
)

/** One thing the phone does to make the server's list match the facts. */
sealed interface PushStep {
    /** Ask Firebase for a device token. */
    data object AskForToken : PushStep

    /** Tell the server this token belongs to the account signed in. */
    data class Register(val token: String) : PushStep

    /** Tell the server to forget this token. */
    data class Remove(val token: String) : PushStep
}

/**
 * When this phone receives push notifications, decided from the facts alone. It is the iPhone's `PushPlan`; change
 * both.
 *
 * The steps are worked out again on every refresh, from what is true at that moment, so the order in which a sign-out,
 * a new token or a change in the system settings arrive does not matter.
 */
object PushPlan {
    /** Push is on only for the account that turned it on, and only while the system allows it. */
    private fun on(f: PushFacts): Boolean =
        f.switchOnFor != null && f.switchOnFor == f.signedIn && f.authorization == PushAuthorization.Allowed

    fun steps(f: PushFacts): List<PushStep> {
        if (!on(f)) return listOfNotNull(f.sent?.let(PushStep::Remove))
        val token = f.token ?: return listOf(PushStep.AskForToken)
        // Registered on every start: the server keeps a token by when it was last written.
        return listOfNotNull(PushStep.Register(token), f.sent?.takeIf { it != token }?.let(PushStep::Remove))
    }

    fun switchShowsOn(f: PushFacts): Boolean = on(f)

    /** Someone is signed in and the system settings say no, whether or not the switch is on. Turning the switch on then
     *  opens the system settings, and the line under it says why. */
    fun showsDenied(f: PushFacts): Boolean = f.signedIn != null && f.authorization == PushAuthorization.Denied
}
