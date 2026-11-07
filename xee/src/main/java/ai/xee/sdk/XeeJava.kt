package ai.xee.sdk

import android.app.Activity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** The answer of a call, on the main thread. */
interface XeeCallback<T> {
    fun onSuccess(value: T)
    fun onError(error: XeeError)
}

/** Callback forms of [Xee]'s `suspend` functions, for Java. */
object XeeJava {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private fun <T> run(callback: XeeCallback<T>, call: suspend () -> T) {
        scope.launch {
            try {
                callback.onSuccess(call())
            } catch (e: XeeError) {
                callback.onError(e)
            }
        }
    }

    @JvmStatic fun identify(id: String, callback: XeeCallback<XeeProfile>) = run(callback) { Xee.identify(id) }
    @JvmStatic fun logout(callback: XeeCallback<XeeProfile>) = run(callback) { Xee.logout() }
    @JvmStatic fun getProfile(callback: XeeCallback<XeeProfile>) = run(callback) { Xee.getProfile() }
    @JvmStatic fun updateProfile(parameters: XeeProfileParameters, callback: XeeCallback<XeeProfile>) = run(callback) { Xee.updateProfile(parameters) }
    @JvmStatic fun getPaywallVariant(id: String, locale: String?, callback: XeeCallback<XeePaywallVariant>) = run(callback) { Xee.getPaywallVariant(id, locale) }
    @JvmStatic fun getPaywallVariantProducts(variant: XeePaywallVariant, callback: XeeCallback<List<XeePaywallVariantProduct>>) = run(callback) { Xee.getPaywallVariantProducts(variant) }
    @JvmStatic fun getView(id: String, locale: String?, callback: XeeCallback<XeeView>) = run(callback) { Xee.getView(id, locale) }
    @JvmStatic fun makePurchase(activity: Activity, product: XeePaywallVariantProduct, callback: XeeCallback<XeePurchaseResult>) = run(callback) { Xee.makePurchase(activity, product) }
    @JvmStatic fun restorePurchases(callback: XeeCallback<XeeProfile>) = run(callback) { Xee.restorePurchases() }
}
