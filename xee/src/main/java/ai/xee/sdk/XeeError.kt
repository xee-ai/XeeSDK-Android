package ai.xee.sdk

/** What went wrong, as a sentence the app can log or show. `code` is for the program. */
class XeeError(val code: Code, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Code {
        NOT_ACTIVATED,
        BAD_ARGUMENT,
        NETWORK,
        SERVER,
        DECODING,
        BILLING_UNAVAILABLE,
        BILLING,
        PRODUCT_NOT_AVAILABLE,
        ALREADY_OWNED,
        PURCHASE_NOT_VERIFIED,
        NOT_FOUND,
    }
}
