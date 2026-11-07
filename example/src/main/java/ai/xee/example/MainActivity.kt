package ai.xee.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ai.xee.sdk.Xee
import ai.xee.sdk.XeeError
import ai.xee.sdk.XeePaywallVariant
import ai.xee.sdk.XeePaywallVariantProduct
import ai.xee.sdk.XeeProfile
import ai.xee.sdk.XeePurchaseResult
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Paywall() } }
    }

    @Composable
    private fun Paywall() {
        val scope = rememberCoroutineScope()
        var status by remember { mutableStateOf("Loading…") }
        var variant by remember { mutableStateOf<XeePaywallVariant?>(null) }
        var products by remember { mutableStateOf<List<XeePaywallVariantProduct>>(emptyList()) }
        var profile by remember { mutableStateOf<XeeProfile?>(null) }
        val premium = profile?.accessLevels?.get("premium")?.isActive == true

        LaunchedEffect(Unit) {
            try {
                profile = Xee.getProfile()
                val loaded = Xee.getPaywallVariant("main")
                variant = loaded
                products = Xee.getPaywallVariantProducts(loaded)
                Xee.logShowPaywallVariant(loaded)
                Xee.track("example_paywall_seen", mapOf("products" to products.size))
                status = "Ready"
            } catch (e: XeeError) {
                status = e.message.orEmpty()
            }
        }

        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(variant?.config?.string("title", "Go premium") ?: "Go premium", style = MaterialTheme.typography.headlineMedium)
            Text("Access: " + if (premium) "PREMIUM" else "FREE")
            Text("Status: $status")
            products.forEach { product ->
                Button(onClick = {
                    scope.launch {
                        try {
                            when (val result = Xee.makePurchase(this@MainActivity, product)) {
                                is XeePurchaseResult.Success -> {
                                    profile = result.profile
                                    status = if (result.verified) "Purchase checked" else "Paid, not checked yet"
                                }
                                XeePurchaseResult.Pending -> status = "Waiting for payment"
                                XeePurchaseResult.UserCancelled -> status = "Cancelled"
                            }
                        } catch (e: XeeError) {
                            status = e.message.orEmpty()
                        }
                    }
                }) { Text("Buy ${product.vendorProductId} ${product.localizedPrice.orEmpty()}") }
            }
            Button(onClick = {
                scope.launch {
                    try {
                        profile = Xee.restorePurchases()
                        status = "Restored"
                    } catch (e: XeeError) {
                        status = e.message.orEmpty()
                    }
                }
            }) { Text("Restore") }
        }
    }
}
