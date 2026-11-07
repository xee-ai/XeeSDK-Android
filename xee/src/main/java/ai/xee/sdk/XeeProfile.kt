package ai.xee.sdk

/** Who the person is to Xee and what they have paid for. */
data class XeeProfile(
    val profileId: String,
    val customerUserId: String?,
    val accessLevels: Map<String, AccessLevel>,
    val subscriptions: Map<String, Subscription>,
) {
    data class AccessLevel(
        val id: String,
        val isActive: Boolean,
        val vendorProductId: String,
        val store: String,
        val isLifetime: Boolean,
        val willRenew: Boolean,
        val isInGracePeriod: Boolean,
        val isRefund: Boolean,
        val expiresAt: String?,
        val billingIssueDetectedAt: String?,
    )

    data class Subscription(
        val store: String,
        val vendorProductId: String,
        val isActive: Boolean,
        val isLifetime: Boolean,
        val willRenew: Boolean,
        val isInGracePeriod: Boolean,
        val isSandbox: Boolean,
        val isRefund: Boolean,
        val expiresAt: String?,
    )
}

/** Facts the app knows about the person. All optional. */
data class XeeProfileParameters(
    val email: String? = null,
    val phoneNumber: String? = null,
    val firstName: String? = null,
    val lastName: String? = null,
    val gender: String? = null,
    val birthday: String? = null,
)

/** Hears about the profile without asking. Called on the main thread. */
fun interface XeeListener {
    fun onProfileLoaded(profile: XeeProfile)
}
