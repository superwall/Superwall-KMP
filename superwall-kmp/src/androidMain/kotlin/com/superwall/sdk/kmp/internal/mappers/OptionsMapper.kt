package com.superwall.sdk.kmp.internal.mappers

import android.net.Uri
import com.superwall.sdk.kmp.models.options.PaywallResource
import com.superwall.sdk.paywall.view.webview.PaywallResource as NativePaywallResource
import com.superwall.sdk.kmp.models.options.AdConsent
import com.superwall.sdk.kmp.models.options.AdConsentStatus
import com.superwall.sdk.kmp.models.options.DeviceTier
import com.superwall.sdk.kmp.models.options.EventTrackingBehavior
import com.superwall.sdk.kmp.models.options.LogLevel
import com.superwall.sdk.kmp.models.options.LogScope
import com.superwall.sdk.kmp.models.options.Logging
import com.superwall.sdk.kmp.models.options.NetworkEnvironment
import com.superwall.sdk.kmp.models.options.PaywallOptions
import com.superwall.sdk.kmp.models.options.PresentationHost
import com.superwall.sdk.kmp.models.options.RestoreFailed
import com.superwall.sdk.kmp.models.options.SuperwallOptions
import com.superwall.sdk.kmp.models.options.TestModeBehavior
import com.superwall.sdk.kmp.models.options.TransactionBackgroundView
import java.util.EnumSet
import com.superwall.sdk.analytics.Tier as NativeTier
import com.superwall.sdk.config.options.AdConsent as NativeAdConsent
import com.superwall.sdk.config.options.AdConsentStatus as NativeAdConsentStatus
import com.superwall.sdk.config.options.EventTrackingBehavior as NativeEventTrackingBehavior
import com.superwall.sdk.config.options.PaywallOptions as NativePaywallOptions
import com.superwall.sdk.config.options.SuperwallOptions as NativeSuperwallOptions
import com.superwall.sdk.logger.LogLevel as NativeLogLevel
import com.superwall.sdk.logger.LogScope as NativeLogScope
import com.superwall.sdk.store.testmode.TestModeBehavior as NativeTestModeBehavior

/**
 * Maps the common [SuperwallOptions] to the native SDK's mutable
 * [NativeSuperwallOptions]. Port of the Flutter host's
 * `PSuperwallOptions.toSdkOptions()` (utils/OptionsMapper.kt) with two
 * deliberate deltas:
 *
 * - `enableExperimentalDeviceVariables` is actually wired (dead in the
 * Flutter layer).
 * - iOS-only options (`shouldBypassAppTransactionCheck`,
 *   `shouldShowWebPurchaseConfirmationAlert`, `transactionBackgroundView`
 *   semantics aside) are documented no-ops here because superwall-android has
 *   no equivalent fields.
 *
 * `PaywallOptions.onBackPressed` is deliberately NOT wired here: the bridge
 * installs an `OnBackPressedAdapter` on the returned native options so the
 * synchronous-callback threading rules live in one place.
 */
internal fun SuperwallOptions.toNative(): NativeSuperwallOptions {
    val native = NativeSuperwallOptions()
    native.paywalls = paywalls.toNative()
    native.networkEnvironment =
        // superwall-android 2.12.0+ builds API and collector URLs from the
        // environment's own scheme and port, so the host stays bare: a port
        // appended to it as well would give `host:port:port`.
        customNetworkEnvironment?.let { custom ->
            NativeSuperwallOptions.NetworkEnvironment.Custom(
                baseHost = custom.baseHost,
                collectorHost = custom.collectorHost,
                scheme = custom.scheme,
                port = custom.port,
            )
        } ?: when (networkEnvironment) {
            NetworkEnvironment.RELEASE -> NativeSuperwallOptions.NetworkEnvironment.Release()
            NetworkEnvironment.RELEASE_CANDIDATE ->
                NativeSuperwallOptions.NetworkEnvironment.ReleaseCandidate()
            NetworkEnvironment.DEVELOPER -> NativeSuperwallOptions.NetworkEnvironment.Developer()
            // superwall-android has no local environment of its own; these are
            // the hosts and ports SuperwallKit's `.local` uses. The ports sit in
            // the hosts because they differ per host and the native port
            // applies to the API and collector alike; it stays null so the
            // hosts aren't given a second one.
            NetworkEnvironment.LOCAL ->
                NativeSuperwallOptions.NetworkEnvironment.Custom(
                    baseHost = "localhost:3000",
                    collectorHost = "localhost:3000",
                    scheme = "https",
                    port = null,
                    subscriptionHost = "localhost:3045",
                    enrichmentHost = "localhost:5999",
                    mmpHost = "localhost:3045",
                )
        }
    // The native SDK derives isExternalDataCollectionEnabled FROM
    // eventTrackingBehavior (the boolean setter rewrites the behavior), so
    // order and precedence matter: apply the deprecated boolean first, then
    // let a non-default typed behavior win. ALL is the common default and is
    // indistinguishable from "unset", so it never overrides the boolean.
    native.isExternalDataCollectionEnabled = isExternalDataCollectionEnabled
    if (eventTrackingBehavior != EventTrackingBehavior.ALL) {
        native.eventTrackingBehavior = eventTrackingBehavior.toNative()
    }
    native.localeIdentifier = localeIdentifier
    native.isGameControllerEnabled = isGameControllerEnabled
    native.enableExperimentalDeviceVariables = enableExperimentalDeviceVariables
    native.passIdentifiersToPlayStore = passIdentifiersToPlayStore
    native.testModeBehavior = testModeBehavior.toNative()
    native.shouldObservePurchases = shouldObservePurchases
    native.useMockReviews = useMockReviews
    native.maxConfigRetryCount = maxConfigRetryCount
    native.enableUserIdSeed = enableUserIdSeed
    // Unset stays the native Unspecified, so a TCF banner's answer still applies.
    adConsent?.let { native.adConsent = it.toNative() }
    customerCenter?.let { native.customerCenter = it.toNative() }
    native.logging = logging.toNative()
    // shouldBypassAppTransactionCheck / storeKitVersion /
    // devServer: iOS-only, no superwall-android counterpart — documented no-op.
    // localResources is not an option natively: the bridge sets it on the
    // Superwall instance right after configure.
    return native
}

/** Maps the common [PaywallOptions] to the native SDK's [NativePaywallOptions]. */
internal fun PaywallOptions.toNative(): NativePaywallOptions {
    val native = NativePaywallOptions()
    native.isHapticFeedbackEnabled = isHapticFeedbackEnabled
    // superwall-android localizes each restore-failed string the app leaves
    // unset (2.9.0+). The common defaults are the English strings, so writing
    // them would pin every device to English: only text that differs from the
    // default is set. An app that passes the English default explicitly gets
    // the localized string too, which reads the same in English.
    val defaultRestoreFailed = RestoreFailed()
    native.restoreFailed =
        NativePaywallOptions.RestoreFailed().also { alert ->
            if (restoreFailed.title != defaultRestoreFailed.title) {
                alert.title = restoreFailed.title
            }
            if (restoreFailed.message != defaultRestoreFailed.message) {
                alert.message = restoreFailed.message
            }
            if (restoreFailed.closeButtonTitle != defaultRestoreFailed.closeButtonTitle) {
                alert.closeButtonTitle = restoreFailed.closeButtonTitle
            }
        }
    native.shouldShowPurchaseFailureAlert = shouldShowPurchaseFailureAlert
    native.shouldShowWebRestorationAlert = shouldShowWebRestorationAlert
    native.shouldPreload = shouldPreload
    native.preloadDeviceOverrides = preloadDeviceOverrides.mapKeys { (tier, _) -> tier.toNative() }
    native.automaticallyDismiss = automaticallyDismiss
    // The native enum only has SPINNER; the common NONE case maps to the
    // native nullable `transactionBackgroundView = null` ("show nothing").
    native.transactionBackgroundView =
        when (transactionBackgroundView) {
            TransactionBackgroundView.SPINNER -> NativePaywallOptions.TransactionBackgroundView.SPINNER
            TransactionBackgroundView.NONE -> null
        }
    native.overrideProductsByName = overrideProductsByName ?: emptyMap()
    native.optimisticLoading = optimisticLoading
    native.timeoutAfter = timeoutAfter
    native.loadingColor = loadingColor
    native.presentationHost =
        when (presentationHost) {
            PresentationHost.ACTIVITY -> NativePaywallOptions.PresentationHost.ACTIVITY
            PresentationHost.IN_WINDOW -> NativePaywallOptions.PresentationHost.IN_WINDOW
        }
    // onBackPressed: installed by the bridge via OnBackPressedAdapter (see KDoc above).
    // shouldShowWebPurchaseConfirmationAlert /
    // notificationPermissionsDenied: iOS-only, no superwall-android
    // counterpart — documented no-op.
    return native
}

/** Maps the common [Logging] configuration to the native nested Logging object. */
internal fun Logging.toNative(): NativeSuperwallOptions.Logging {
    val native = NativeSuperwallOptions.Logging()
    // Unset keeps superwall-android's own default (warn).
    level?.let { native.level = it.toNative() }
    val nativeScopes = EnumSet.noneOf(NativeLogScope::class.java)
    // iOS-only scopes have no native counterpart and are left out.
    scopes.forEach { scope -> scope.toNative()?.let(nativeScopes::add) }
    if (nativeScopes.isNotEmpty()) {
        native.scopes = nativeScopes
    }
    return native
}

// ---- AdConsent ----------------------------------------------------------------

internal fun AdConsent.toNative(): NativeAdConsent =
    NativeAdConsent.Custom(
        adUserData = adUserData.toNative(),
        adPersonalization = adPersonalization.toNative(),
    )

/** [NativeAdConsent.Unspecified], the native "never set", is `null`. */
internal fun NativeAdConsent.toKmp(): AdConsent? =
    when (this) {
        is NativeAdConsent.Custom ->
            AdConsent(
                adUserData = adUserData.toKmp(),
                adPersonalization = adPersonalization.toKmp(),
            )
        NativeAdConsent.Unspecified -> null
    }

private fun AdConsentStatus.toNative(): NativeAdConsentStatus =
    when (this) {
        AdConsentStatus.GRANTED -> NativeAdConsentStatus.Granted
        AdConsentStatus.DENIED -> NativeAdConsentStatus.Denied
    }

private fun NativeAdConsentStatus.toKmp(): AdConsentStatus =
    when (this) {
        NativeAdConsentStatus.Granted -> AdConsentStatus.GRANTED
        NativeAdConsentStatus.Denied -> AdConsentStatus.DENIED
    }

// ---- TestModeBehavior -------------------------------------------------------

internal fun EventTrackingBehavior.toNative(): NativeEventTrackingBehavior =
    when (this) {
        EventTrackingBehavior.ALL -> NativeEventTrackingBehavior.ALL
        EventTrackingBehavior.SUPERWALL_ONLY -> NativeEventTrackingBehavior.SUPERWALL_ONLY
        EventTrackingBehavior.NONE -> NativeEventTrackingBehavior.NONE
    }

internal fun NativeEventTrackingBehavior.toKmp(): EventTrackingBehavior =
    when (this) {
        NativeEventTrackingBehavior.ALL -> EventTrackingBehavior.ALL
        NativeEventTrackingBehavior.SUPERWALL_ONLY -> EventTrackingBehavior.SUPERWALL_ONLY
        NativeEventTrackingBehavior.NONE -> EventTrackingBehavior.NONE
    }

internal fun TestModeBehavior.toNative(): NativeTestModeBehavior =
    when (this) {
        TestModeBehavior.AUTOMATIC -> NativeTestModeBehavior.AUTOMATIC
        TestModeBehavior.WHEN_ENABLED_FOR_USER -> NativeTestModeBehavior.WHEN_ENABLED_FOR_USER
        TestModeBehavior.NEVER -> NativeTestModeBehavior.NEVER
        TestModeBehavior.ALWAYS -> NativeTestModeBehavior.ALWAYS
    }

internal fun NativeTestModeBehavior.toKmp(): TestModeBehavior =
    when (this) {
        NativeTestModeBehavior.AUTOMATIC -> TestModeBehavior.AUTOMATIC
        NativeTestModeBehavior.WHEN_ENABLED_FOR_USER -> TestModeBehavior.WHEN_ENABLED_FOR_USER
        NativeTestModeBehavior.NEVER -> TestModeBehavior.NEVER
        NativeTestModeBehavior.ALWAYS -> TestModeBehavior.ALWAYS
    }

// ---- DeviceTier --------------------------------------------------------------

internal fun DeviceTier.toNative(): NativeTier =
    when (this) {
        DeviceTier.ULTRA_LOW -> NativeTier.ULTRA_LOW
        DeviceTier.LOW -> NativeTier.LOW
        DeviceTier.MID -> NativeTier.MID
        DeviceTier.HIGH -> NativeTier.HIGH
        DeviceTier.ULTRA_HIGH -> NativeTier.ULTRA_HIGH
        DeviceTier.UNKNOWN -> NativeTier.UNKNOWN
    }

internal fun NativeTier.toKmp(): DeviceTier =
    when (this) {
        NativeTier.ULTRA_LOW -> DeviceTier.ULTRA_LOW
        NativeTier.LOW -> DeviceTier.LOW
        NativeTier.MID -> DeviceTier.MID
        NativeTier.HIGH -> DeviceTier.HIGH
        NativeTier.ULTRA_HIGH -> DeviceTier.ULTRA_HIGH
        NativeTier.UNKNOWN -> DeviceTier.UNKNOWN
    }

// ---- LogLevel ----------------------------------------------------------------

internal fun LogLevel.toNative(): NativeLogLevel =
    when (this) {
        LogLevel.DEBUG -> NativeLogLevel.debug
        LogLevel.INFO -> NativeLogLevel.info
        LogLevel.WARN -> NativeLogLevel.warn
        LogLevel.ERROR -> NativeLogLevel.error
        LogLevel.NONE -> NativeLogLevel.none
    }

internal fun NativeLogLevel.toKmp(): LogLevel =
    when (this) {
        NativeLogLevel.debug -> LogLevel.DEBUG
        NativeLogLevel.info -> LogLevel.INFO
        NativeLogLevel.warn -> LogLevel.WARN
        NativeLogLevel.error -> LogLevel.ERROR
        NativeLogLevel.none -> LogLevel.NONE
    }

/**
 * Maps a native log-level string (the native delegate's `handleLog` passes
 * `level.toString()`, e.g. `"DEBUG"`) to the common [LogLevel]. Returns `null`
 * when unmappable so the caller can apply the documented degrade rule
 * ([LogLevel.DEBUG] + `info["rawLevel"]`).
 */
internal fun logLevelFromNativeString(raw: String): LogLevel? =
    when (raw.trim().uppercase()) {
        "DEBUG" -> LogLevel.DEBUG
        "INFO" -> LogLevel.INFO
        "WARN" -> LogLevel.WARN
        "ERROR" -> LogLevel.ERROR
        "NONE" -> LogLevel.NONE
        else -> null
    }

// ---- LogScope ----------------------------------------------------------------

/** `null` for the iOS-only [LogScope.ANALYTICS] and [LogScope.GRANTED_ENTITLEMENTS]. */
internal fun LogScope.toNative(): NativeLogScope? =
    when (this) {
        LogScope.LOCALIZATION_MANAGER -> NativeLogScope.localizationManager
        LogScope.BOUNCE_BUTTON -> NativeLogScope.bounceButton
        LogScope.CORE_DATA -> NativeLogScope.coreData
        LogScope.CONFIG_MANAGER -> NativeLogScope.configManager
        LogScope.IDENTITY_MANAGER -> NativeLogScope.identityManager
        LogScope.DEBUG_MANAGER -> NativeLogScope.debugManager
        LogScope.DEBUG_VIEW_CONTROLLER -> NativeLogScope.debugView
        LogScope.LOCALIZATION_VIEW_CONTROLLER -> NativeLogScope.localizationView
        LogScope.GAME_CONTROLLER_MANAGER -> NativeLogScope.gameControllerManager
        LogScope.DEVICE -> NativeLogScope.device
        LogScope.NETWORK -> NativeLogScope.network
        LogScope.PAYWALL_EVENTS -> NativeLogScope.paywallEvents
        LogScope.PRODUCTS_MANAGER -> NativeLogScope.productsManager
        LogScope.STORE_KIT_MANAGER -> NativeLogScope.storeKitManager
        LogScope.PLACEMENTS -> NativeLogScope.placements
        LogScope.RECEIPTS -> NativeLogScope.receipts
        LogScope.SUPERWALL_CORE -> NativeLogScope.superwallCore
        LogScope.PAYWALL_PRESENTATION -> NativeLogScope.paywallPresentation
        LogScope.TRANSACTIONS -> NativeLogScope.transactions
        LogScope.PAYWALL_VIEW_CONTROLLER -> NativeLogScope.paywallView
        LogScope.CACHE -> NativeLogScope.cache
        LogScope.ALL -> NativeLogScope.all
        LogScope.WEB_ENTITLEMENTS -> NativeLogScope.webEntitlements
        LogScope.CUSTOMER_CENTER -> NativeLogScope.customerCenter
        LogScope.CUSTOMER_INFO -> NativeLogScope.customerInfo
        LogScope.JS_EVALUATOR -> NativeLogScope.jsEvaluator
        LogScope.PAYWALL_TRANSACTIONS -> NativeLogScope.paywallTransactions
        LogScope.NATIVE_PURCHASE_CONTROLLER -> NativeLogScope.nativePurchaseController
        LogScope.DEEP_LINKS -> NativeLogScope.deepLinks
        LogScope.BILLING -> NativeLogScope.billing
        LogScope.ANALYTICS, LogScope.GRANTED_ENTITLEMENTS -> null
    }

/**
 * Maps a native [NativeLogScope] to the common [LogScope]. Every
 * superwall-android 2.10.2 scope has a counterpart; the nullable return keeps
 * the documented degrade rule ([LogScope.ALL] + `info["rawScope"]`) for
 * scopes added later.
 */
internal fun NativeLogScope.toKmp(): LogScope? =
    when (this) {
        NativeLogScope.localizationManager -> LogScope.LOCALIZATION_MANAGER
        NativeLogScope.bounceButton -> LogScope.BOUNCE_BUTTON
        NativeLogScope.coreData -> LogScope.CORE_DATA
        NativeLogScope.configManager -> LogScope.CONFIG_MANAGER
        NativeLogScope.identityManager -> LogScope.IDENTITY_MANAGER
        NativeLogScope.debugManager -> LogScope.DEBUG_MANAGER
        NativeLogScope.debugView -> LogScope.DEBUG_VIEW_CONTROLLER
        NativeLogScope.localizationView -> LogScope.LOCALIZATION_VIEW_CONTROLLER
        NativeLogScope.gameControllerManager -> LogScope.GAME_CONTROLLER_MANAGER
        NativeLogScope.device -> LogScope.DEVICE
        NativeLogScope.network -> LogScope.NETWORK
        NativeLogScope.paywallEvents -> LogScope.PAYWALL_EVENTS
        NativeLogScope.productsManager -> LogScope.PRODUCTS_MANAGER
        NativeLogScope.storeKitManager -> LogScope.STORE_KIT_MANAGER
        NativeLogScope.placements -> LogScope.PLACEMENTS
        NativeLogScope.receipts -> LogScope.RECEIPTS
        NativeLogScope.superwallCore -> LogScope.SUPERWALL_CORE
        NativeLogScope.paywallPresentation -> LogScope.PAYWALL_PRESENTATION
        NativeLogScope.transactions -> LogScope.TRANSACTIONS
        NativeLogScope.paywallView -> LogScope.PAYWALL_VIEW_CONTROLLER
        NativeLogScope.cache -> LogScope.CACHE
        NativeLogScope.all -> LogScope.ALL
        NativeLogScope.webEntitlements -> LogScope.WEB_ENTITLEMENTS
        NativeLogScope.customerInfo -> LogScope.CUSTOMER_INFO
        NativeLogScope.jsEvaluator -> LogScope.JS_EVALUATOR
        NativeLogScope.paywallTransactions -> LogScope.PAYWALL_TRANSACTIONS
        NativeLogScope.nativePurchaseController -> LogScope.NATIVE_PURCHASE_CONTROLLER
        NativeLogScope.deepLinks -> LogScope.DEEP_LINKS
        NativeLogScope.customerCenter -> LogScope.CUSTOMER_CENTER
        NativeLogScope.billing -> LogScope.BILLING
    }

/**
 * Maps a native log-scope string (the native delegate's `handleLog` passes
 * `scope.toString()`, which is the camelCase enum name, e.g.
 * `"paywallPresentation"`) to the common [LogScope]. Returns `null` when
 * unmappable so the caller can degrade to [LogScope.ALL] + `info["rawScope"]`.
 */
internal fun logScopeFromNativeString(raw: String): LogScope? {
    val trimmed = raw.trim()
    val native =
        NativeLogScope.entries.firstOrNull { it.name == trimmed }
            ?: NativeLogScope.entries.firstOrNull { it.name.equals(trimmed, ignoreCase = true) }
    return native?.toKmp()
}

// ---- Local resources ----------------------------------------------------------

internal fun Map<String, PaywallResource>.toNative(): Map<String, NativePaywallResource> =
    mapValues { (_, resource) ->
        when (resource) {
            is PaywallResource.FromUri -> NativePaywallResource.FromUri(Uri.parse(resource.uri))
            is PaywallResource.FromAndroidResource -> NativePaywallResource.FromResources(resource.resourceId)
        }
    }
