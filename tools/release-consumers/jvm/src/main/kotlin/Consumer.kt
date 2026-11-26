import androidx.compose.runtime.Composable
import com.quietmetrix.analytics.*
import com.quietmetrix.analytics.compose.*
import com.quietmetrix.analytics.debug.QuietMetrixDebugOverlay

fun configurePublishedSdk() {
    QuietMetrix.init(QuietMetrixConfig(storageKeyPrefix = "consumer_", trackingAllowedByDefault = false))
    setCookieConsent(false)
    check(!isTrackingAllowed())
    QuietMetrix.setAnalyticsEnabled(false)
    // Resolve through the public named API from the published artifact (not project sources).
    when (val decision = resolveNamedExperiment("proof_named")) {
        is NamedExperimentDecision.Ready -> recordNamedExperimentExposure(decision)
        else -> Unit
    }
    observeNamedExperiment("proof_named") {}.close()
    QuietMetrix.stop()
}

@Composable
fun PublishedExperimentPlacement() {
    ExperimentElement("login_banner", control = {}, content = {})
    ExperimentVariants("login_banner", variantA = {}, variantB = {})
    NamedExperimentVariants("proof_named", fallback = {}) { _ -> }
    QuietMetrixDebugOverlay()
}
