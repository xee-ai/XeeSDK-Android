package ai.xee.example

import android.app.Application
import ai.xee.sdk.Xee
import ai.xee.sdk.XeeConfig
import ai.xee.sdk.XeeForTesting

class ExampleApp : Application() {
    @OptIn(XeeForTesting::class)
    override fun onCreate() {
        super.onCreate()
        val config = XeeConfig.Builder(BuildConfig.XEE_KEY).serverUrl(BuildConfig.XEE_SERVER)
        if (BuildConfig.FAKE_BILLING) config.billingGateway(FakeStore())
        Xee.activate(this, config.build())
    }
}
