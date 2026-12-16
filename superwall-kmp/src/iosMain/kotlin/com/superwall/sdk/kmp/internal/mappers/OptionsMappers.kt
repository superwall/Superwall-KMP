@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.superwall.sdk.kmp.internal.mappers

import com.superwall.sdk.kmp.models.options.PaywallResource
import com.superwall.sdk.kmp.models.options.DevServer
import com.superwall.sdk.kmp.internal.interop.SWB_NETWORK_ENVIRONMENT_LOCAL
import com.superwall.sdk.kmp.internal.interop.SWB_EVENT_TRACKING_BEHAVIOR_ALL
import com.superwall.sdk.kmp.internal.interop.SWB_EVENT_TRACKING_BEHAVIOR_NONE
import com.superwall.sdk.kmp.internal.interop.SWB_EVENT_TRACKING_BEHAVIOR_SUPERWALL_ONLY
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_ALL
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_ANALYTICS
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_CUSTOMER_CENTER
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_GRANTED_ENTITLEMENTS
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_WEB_ENTITLEMENTS
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_BOUNCE_BUTTON
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_CACHE
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_CONFIG_MANAGER
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_CORE_DATA
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_DEBUG_MANAGER
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_DEBUG_VIEW_CONTROLLER
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_DEVICE
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_GAME_CONTROLLER_MANAGER
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_IDENTITY_MANAGER
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_LOCALIZATION_MANAGER
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_LOCALIZATION_VIEW_CONTROLLER
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_NETWORK
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_PAYWALL_EVENTS
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_PAYWALL_PRESENTATION
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_PAYWALL_VIEW_CONTROLLER
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_PLACEMENTS
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_PRODUCTS_MANAGER
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_RECEIPTS
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_STORE_KIT_MANAGER
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_SUPERWALL_CORE
import com.superwall.sdk.kmp.internal.interop.SWB_LOG_SCOPE_TRANSACTIONS
import com.superwall.sdk.kmp.internal.interop.SWB_NETWORK_ENVIRONMENT_DEVELOPER
import com.superwall.sdk.kmp.internal.interop.SWB_NETWORK_ENVIRONMENT_RELEASE
import com.superwall.sdk.kmp.internal.interop.SWB_NETWORK_ENVIRONMENT_RELEASE_CANDIDATE
import com.superwall.sdk.kmp.internal.interop.SWB_STORE_KIT_VERSION_STOREKIT1
import com.superwall.sdk.kmp.internal.interop.SWB_STORE_KIT_VERSION_STOREKIT2
import com.superwall.sdk.kmp.internal.interop.SWB_TEST_MODE_BEHAVIOR_ALWAYS
import com.superwall.sdk.kmp.internal.interop.SWB_TEST_MODE_BEHAVIOR_AUTOMATIC
import com.superwall.sdk.kmp.internal.interop.SWB_TEST_MODE_BEHAVIOR_NEVER
import com.superwall.sdk.kmp.internal.interop.SWB_TEST_MODE_BEHAVIOR_WHEN_ENABLED_FOR_USER
import com.superwall.sdk.kmp.internal.interop.SWB_TRANSACTION_BACKGROUND_VIEW_NONE
import com.superwall.sdk.kmp.internal.interop.SWB_TRANSACTION_BACKGROUND_VIEW_SPINNER
import com.superwall.sdk.kmp.internal.ios.interop.SWBAdConsent
import com.superwall.sdk.kmp.internal.ios.interop.SWBIdentityOptions
import com.superwall.sdk.kmp.internal.ios.interop.SWBInterfaceStyle
import com.superwall.sdk.kmp.internal.ios.interop.SWBInterfaceStyleAutomatic
import com.superwall.sdk.kmp.internal.ios.interop.SWBInterfaceStyleDark
import com.superwall.sdk.kmp.internal.ios.interop.SWBInterfaceStyleLight
import com.superwall.sdk.kmp.internal.ios.interop.SWBLogLevel
import com.superwall.sdk.kmp.internal.ios.interop.SWBLogLevelDebug
import com.superwall.sdk.kmp.internal.ios.interop.SWBLogLevelError
import com.superwall.sdk.kmp.internal.ios.interop.SWBLogLevelInfo
import com.superwall.sdk.kmp.internal.ios.interop.SWBLogLevelNone
import com.superwall.sdk.kmp.internal.ios.interop.SWBLogLevelWarn
import com.superwall.sdk.kmp.internal.ios.interop.SWBLoggingOptions
import com.superwall.sdk.kmp.internal.ios.interop.SWBNotificationPermissionsDeniedOptions
import com.superwall.sdk.kmp.internal.ios.interop.SWBPaywallOptions
import com.superwall.sdk.kmp.internal.ios.interop.SWBRestoreFailedOptions
import com.superwall.sdk.kmp.internal.ios.interop.SWBSuperwallOptions
import com.superwall.sdk.kmp.models.identity.IdentityOptions
import com.superwall.sdk.kmp.models.options.AdConsent
import com.superwall.sdk.kmp.models.options.AdConsentStatus
import com.superwall.sdk.kmp.models.options.EventTrackingBehavior
import com.superwall.sdk.kmp.models.options.InterfaceStyle
import com.superwall.sdk.kmp.models.options.LogLevel
import com.superwall.sdk.kmp.models.options.LogScope
import com.superwall.sdk.kmp.models.options.NetworkEnvironment
import com.superwall.sdk.kmp.models.options.PaywallOptions
import com.superwall.sdk.kmp.models.options.StoreKitVersion
import com.superwall.sdk.kmp.models.options.SuperwallOptions
import com.superwall.sdk.kmp.models.options.TestModeBehavior
import com.superwall.sdk.kmp.models.options.TransactionBackgroundView
import platform.Foundation.NSNumber

// ---------------------------------------------------------------------------
// Options (common -> SWB). The facade always hands the bridge fully-defaulted
// common options, so every SWB field is set explicitly; the SWB envelopes'
// "nil = keep native default" convention is only exercised when the whole
// options object is absent. Android-only members (preloadDeviceOverrides,
// onBackPressed, passIdentifiersToPlayStore, useMockReviews) have no iOS
// counterpart and are intentionally not mapped, nor are the Android-only
// PaywallOptions optimisticLoading, timeoutAfter and presentationHost.
// ---------------------------------------------------------------------------

internal fun SuperwallOptions.toSWB(): SWBSuperwallOptions {
    val options = SWBSuperwallOptions()
    options.setPaywalls(paywalls.toSWB())
    options.setNetworkEnvironment(NSNumber(long = networkEnvironment.toSWBRaw()))
    // SuperwallKit's custom environment is one "scheme://host[:port]" string;
    // it has no setting for the collector host and sends events to that domain.
    customNetworkEnvironment?.let { custom ->
        val port = custom.port?.let { ":$it" } ?: ""
        options.setCustomNetworkEnvironmentDomain("${custom.scheme}://${custom.baseHost}$port")
    }
    if (localResources.isNotEmpty()) {
        // Android resource ids mean nothing here and are left out.
        val urls: Map<String, String> =
            localResources.mapNotNull { (id, resource) -> (resource as? PaywallResource.FromUri)?.let { id to it.uri } }.toMap()
        @Suppress("UNCHECKED_CAST")
        options.setLocalResources(urls as Map<Any?, *>)
    }
    when (val server = devServer) {
        null -> Unit
        // The empty string is the bridge's spelling of DevServer.default.
        DevServer.Default -> options.setDevServerUrl("")
        is DevServer.Url -> options.setDevServerUrl(server.url)
    }
    options.setIsExternalDataCollectionEnabled(NSNumber(bool = isExternalDataCollectionEnabled))
    // ALL is the common default and indistinguishable from "unset"; leaving
    // the SWB field nil lets the deprecated boolean keep its effect (the
    // native setter derives one from the other — same rule as androidMain).
    if (eventTrackingBehavior != EventTrackingBehavior.ALL) {
        options.setEventTrackingBehavior(NSNumber(long = eventTrackingBehavior.toSWBRaw()))
    }
    options.setLocaleIdentifier(localeIdentifier)
    options.setIsGameControllerEnabled(NSNumber(bool = isGameControllerEnabled))
    options.setEnableExperimentalDeviceVariables(NSNumber(bool = enableExperimentalDeviceVariables))
    options.setTestModeBehavior(NSNumber(long = testModeBehavior.toSWBRaw()))
    options.setShouldObservePurchases(NSNumber(bool = shouldObservePurchases))
    options.setShouldBypassAppTransactionCheck(NSNumber(bool = shouldBypassAppTransactionCheck))
    options.setMaxConfigRetryCount(NSNumber(int = maxConfigRetryCount))
    options.setEnableUserIdSeed(NSNumber(bool = enableUserIdSeed))
    storeKitVersion?.let { version ->
        options.setStoreKitVersion(
            NSNumber(
                long = when (version) {
                    StoreKitVersion.STOREKIT1 -> SWB_STORE_KIT_VERSION_STOREKIT1
                    StoreKitVersion.STOREKIT2 -> SWB_STORE_KIT_VERSION_STOREKIT2
                },
            ),
        )
    }
    options.setLogging(
        SWBLoggingOptions().also { swbLogging ->
            // Unset keeps SuperwallKit's own default (warn).
            logging.level?.let { swbLogging.setLevel(NSNumber(long = logLevelToSWB(it))) }
            // Android-only scopes have no SuperwallKit counterpart and are left
            // out; when that leaves none, the native default scopes stay.
            val swbScopes = logging.scopes.mapNotNull { scope -> logScopeToSWB(scope)?.let { NSNumber(long = it) } }
            if (swbScopes.isNotEmpty() || logging.scopes.isEmpty()) swbLogging.setScopes(swbScopes)
        },
    )
    // Unset stays nil, so a TCF consent banner's stored answer still applies.
    adConsent?.let { options.setAdConsent(it.toSWB()) }
    customerCenter?.let { options.setCustomerCenter(it.toSWB()) }
    return options
}

internal fun AdConsent.toSWB(): SWBAdConsent =
    // Positional, as the other SWB initializers are called: (adUserDataGranted, adPersonalizationGranted).
    SWBAdConsent(
        adUserData == AdConsentStatus.GRANTED,
        adPersonalization == AdConsentStatus.GRANTED,
    )

internal fun SWBAdConsent.toModel(): AdConsent =
    AdConsent(
        adUserData = if (adUserDataGranted()) AdConsentStatus.GRANTED else AdConsentStatus.DENIED,
        adPersonalization = if (adPersonalizationGranted()) AdConsentStatus.GRANTED else AdConsentStatus.DENIED,
    )

internal fun PaywallOptions.toSWB(): SWBPaywallOptions {
    val options = SWBPaywallOptions()
    options.setIsHapticFeedbackEnabled(NSNumber(bool = isHapticFeedbackEnabled))
    options.setRestoreFailed(
        SWBRestoreFailedOptions().also { swbRestoreFailed ->
            swbRestoreFailed.setTitle(restoreFailed.title)
            swbRestoreFailed.setMessage(restoreFailed.message)
            swbRestoreFailed.setCloseButtonTitle(restoreFailed.closeButtonTitle)
        },
    )
    options.setShouldShowWebRestorationAlert(NSNumber(bool = shouldShowWebRestorationAlert))
    options.setShouldShowPurchaseFailureAlert(NSNumber(bool = shouldShowPurchaseFailureAlert))
    options.setShouldPreload(NSNumber(bool = shouldPreload))
    options.setAutomaticallyDismiss(NSNumber(bool = automaticallyDismiss))
    options.setTransactionBackgroundView(
        NSNumber(
            long = when (transactionBackgroundView) {
                TransactionBackgroundView.SPINNER -> SWB_TRANSACTION_BACKGROUND_VIEW_SPINNER
                TransactionBackgroundView.NONE -> SWB_TRANSACTION_BACKGROUND_VIEW_NONE
            },
        ),
    )
    overrideProductsByName?.let { overrides ->
        @Suppress("UNCHECKED_CAST")
        options.setOverrideProductsByName(overrides as Map<Any?, *>)
    }
    options.setShouldShowWebPurchaseConfirmationAlert(NSNumber(bool = shouldShowWebPurchaseConfirmationAlert))
    notificationPermissionsDenied?.let { alert ->
        options.setNotificationPermissionsDenied(
            SWBNotificationPermissionsDeniedOptions().also {
                it.setTitle(alert.title)
                it.setMessage(alert.message)
                it.setActionButtonTitle(alert.actionButtonTitle)
                it.setCloseButtonTitle(alert.closeButtonTitle)
            },
        )
    }
    return options
}

internal fun IdentityOptions.toSWB(): SWBIdentityOptions = SWBIdentityOptions(restorePaywallAssignments)

private fun NetworkEnvironment.toSWBRaw(): Long =
    when (this) {
        NetworkEnvironment.RELEASE -> SWB_NETWORK_ENVIRONMENT_RELEASE
        NetworkEnvironment.RELEASE_CANDIDATE -> SWB_NETWORK_ENVIRONMENT_RELEASE_CANDIDATE
        NetworkEnvironment.DEVELOPER -> SWB_NETWORK_ENVIRONMENT_DEVELOPER
        NetworkEnvironment.LOCAL -> SWB_NETWORK_ENVIRONMENT_LOCAL
    }

internal fun EventTrackingBehavior.toSWBRaw(): Long =
    when (this) {
        EventTrackingBehavior.ALL -> SWB_EVENT_TRACKING_BEHAVIOR_ALL
        EventTrackingBehavior.SUPERWALL_ONLY -> SWB_EVENT_TRACKING_BEHAVIOR_SUPERWALL_ONLY
        EventTrackingBehavior.NONE -> SWB_EVENT_TRACKING_BEHAVIOR_NONE
    }

/** The reverse of [toSWBRaw]; an unknown raw value reads as the native default, ALL. */
internal fun eventTrackingBehaviorFromSWBRaw(raw: Long): EventTrackingBehavior =
    when (raw) {
        SWB_EVENT_TRACKING_BEHAVIOR_SUPERWALL_ONLY -> EventTrackingBehavior.SUPERWALL_ONLY
        SWB_EVENT_TRACKING_BEHAVIOR_NONE -> EventTrackingBehavior.NONE
        else -> EventTrackingBehavior.ALL
    }

private fun TestModeBehavior.toSWBRaw(): Long =
    when (this) {
        TestModeBehavior.AUTOMATIC -> SWB_TEST_MODE_BEHAVIOR_AUTOMATIC
        TestModeBehavior.WHEN_ENABLED_FOR_USER -> SWB_TEST_MODE_BEHAVIOR_WHEN_ENABLED_FOR_USER
        TestModeBehavior.NEVER -> SWB_TEST_MODE_BEHAVIOR_NEVER
        TestModeBehavior.ALWAYS -> SWB_TEST_MODE_BEHAVIOR_ALWAYS
    }

internal fun InterfaceStyle?.toSWB(): SWBInterfaceStyle =
    when (this) {
        null, InterfaceStyle.AUTOMATIC -> SWBInterfaceStyleAutomatic
        InterfaceStyle.LIGHT -> SWBInterfaceStyleLight
        InterfaceStyle.DARK -> SWBInterfaceStyleDark
    }

// ---------------------------------------------------------------------------
// Log level / scope. The SWB enum typealiases all collapse to NSInteger in
// Kotlin, so these are named functions rather than extensions to keep the
// enums from aliasing each other.
// ---------------------------------------------------------------------------

internal fun logLevelToSWB(level: LogLevel): SWBLogLevel =
    when (level) {
        LogLevel.DEBUG -> SWBLogLevelDebug
        LogLevel.INFO -> SWBLogLevelInfo
        LogLevel.WARN -> SWBLogLevelWarn
        LogLevel.ERROR -> SWBLogLevelError
        LogLevel.NONE -> SWBLogLevelNone
    }

internal fun logLevelFromSWB(level: SWBLogLevel): LogLevel =
    when (level) {
        SWBLogLevelDebug -> LogLevel.DEBUG
        SWBLogLevelInfo -> LogLevel.INFO
        SWBLogLevelWarn -> LogLevel.WARN
        SWBLogLevelError -> LogLevel.ERROR
        SWBLogLevelNone -> LogLevel.NONE
        // Unknown native case: documented fallback.
        else -> LogLevel.DEBUG
    }

/**
 * Maps a common [LogScope] to the SWB raw value (the `SWBLogScope` raw Int —
 * carried as an NSNumber across the bridge), or `null` for the Android-only
 * scopes, which SuperwallKit has no counterpart for.
 */
internal fun logScopeToSWB(scope: LogScope): Long? =
    when (scope) {
        LogScope.LOCALIZATION_MANAGER -> SWB_LOG_SCOPE_LOCALIZATION_MANAGER
        LogScope.BOUNCE_BUTTON -> SWB_LOG_SCOPE_BOUNCE_BUTTON
        LogScope.CORE_DATA -> SWB_LOG_SCOPE_CORE_DATA
        LogScope.CONFIG_MANAGER -> SWB_LOG_SCOPE_CONFIG_MANAGER
        LogScope.IDENTITY_MANAGER -> SWB_LOG_SCOPE_IDENTITY_MANAGER
        LogScope.DEBUG_MANAGER -> SWB_LOG_SCOPE_DEBUG_MANAGER
        LogScope.DEBUG_VIEW_CONTROLLER -> SWB_LOG_SCOPE_DEBUG_VIEW_CONTROLLER
        LogScope.LOCALIZATION_VIEW_CONTROLLER -> SWB_LOG_SCOPE_LOCALIZATION_VIEW_CONTROLLER
        LogScope.GAME_CONTROLLER_MANAGER -> SWB_LOG_SCOPE_GAME_CONTROLLER_MANAGER
        LogScope.DEVICE -> SWB_LOG_SCOPE_DEVICE
        LogScope.NETWORK -> SWB_LOG_SCOPE_NETWORK
        LogScope.PAYWALL_EVENTS -> SWB_LOG_SCOPE_PAYWALL_EVENTS
        LogScope.PRODUCTS_MANAGER -> SWB_LOG_SCOPE_PRODUCTS_MANAGER
        LogScope.STORE_KIT_MANAGER -> SWB_LOG_SCOPE_STORE_KIT_MANAGER
        LogScope.PLACEMENTS -> SWB_LOG_SCOPE_PLACEMENTS
        LogScope.RECEIPTS -> SWB_LOG_SCOPE_RECEIPTS
        LogScope.SUPERWALL_CORE -> SWB_LOG_SCOPE_SUPERWALL_CORE
        LogScope.PAYWALL_PRESENTATION -> SWB_LOG_SCOPE_PAYWALL_PRESENTATION
        LogScope.TRANSACTIONS -> SWB_LOG_SCOPE_TRANSACTIONS
        LogScope.PAYWALL_VIEW_CONTROLLER -> SWB_LOG_SCOPE_PAYWALL_VIEW_CONTROLLER
        LogScope.CACHE -> SWB_LOG_SCOPE_CACHE
        LogScope.ALL -> SWB_LOG_SCOPE_ALL
        LogScope.ANALYTICS -> SWB_LOG_SCOPE_ANALYTICS
        LogScope.WEB_ENTITLEMENTS -> SWB_LOG_SCOPE_WEB_ENTITLEMENTS
        LogScope.GRANTED_ENTITLEMENTS -> SWB_LOG_SCOPE_GRANTED_ENTITLEMENTS
        LogScope.CUSTOMER_CENTER -> SWB_LOG_SCOPE_CUSTOMER_CENTER
        LogScope.CUSTOMER_INFO,
        LogScope.JS_EVALUATOR,
        LogScope.PAYWALL_TRANSACTIONS,
        LogScope.NATIVE_PURCHASE_CONTROLLER,
        LogScope.DEEP_LINKS,
        LogScope.BILLING,
        -> null
    }

/**
 * Maps the raw native level string delivered by `handleLog` (e.g. `"DEBUG"`)
 * to a common [LogLevel], or `null` when unmappable — the caller preserves
 * the raw string under `info["rawLevel"]` per the BridgeListener contract.
 */
internal fun logLevelFromRawName(raw: String): LogLevel? {
    val normalized = raw.normalizedEnumKey()
    return LogLevel.entries.firstOrNull { it.name.normalizedEnumKey() == normalized }
}

/**
 * Maps the raw native scope string delivered by `handleLog` (camelCase, e.g.
 * `"paywallPresentation"`) to a common [LogScope], or `null` when unmappable
 * (a scope newer than the wrapper) — the caller falls back to
 * [LogScope.ALL] and preserves `info["rawScope"]`.
 */
internal fun logScopeFromRawName(raw: String): LogScope? {
    val normalized = raw.normalizedEnumKey()
    return LogScope.entries.firstOrNull { it.name.normalizedEnumKey() == normalized }
}

/** Normalizes `SNAKE_CASE`/`camelCase`/`kebab-case` spellings for comparison. */
internal fun String.normalizedEnumKey(): String =
    lowercase().replace("_", "").replace("-", "").replace(" ", "")
