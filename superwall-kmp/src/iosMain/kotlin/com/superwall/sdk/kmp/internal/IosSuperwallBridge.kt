@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.superwall.sdk.kmp.internal

import com.superwall.sdk.kmp.internal.interop.SWB_CONFIGURATION_STATUS_FAILED
import com.superwall.sdk.kmp.internal.interop.SWB_CONFIGURATION_STATUS_CONFIGURED
import com.superwall.sdk.kmp.CustomerCenterDelegate
import com.superwall.sdk.kmp.EmbeddedPaywall
import com.superwall.sdk.kmp.PaywallPresentationHandler
import com.superwall.sdk.kmp.PaywallViewCallback
import com.superwall.sdk.kmp.internal.adapters.CustomerCenterDelegateAdapter
import com.superwall.sdk.kmp.models.customercenter.CustomerCenterConfiguration
import com.superwall.sdk.kmp.models.paywall.PaywallOverrides
import com.superwall.sdk.kmp.models.store.ObservedPurchase
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import platform.GameController.GCControllerElement
import platform.GameController.GCExtendedGamepad
import platform.UIKit.UIViewController
import com.superwall.sdk.kmp.PurchaseController
import com.superwall.sdk.kmp.SuperwallError
import com.superwall.sdk.kmp.internal.adapters.DelegateAdapter
import com.superwall.sdk.kmp.internal.adapters.PresentationHandlerAdapter
import com.superwall.sdk.kmp.internal.adapters.PurchaseControllerAdapter
import com.superwall.sdk.kmp.internal.interop.NSAnySanitizer
import com.superwall.sdk.kmp.internal.interop.awaitCompletion
import com.superwall.sdk.kmp.internal.interop.awaitVoidCompletion
import com.superwall.sdk.kmp.internal.ios.interop.SWBConfigurationStatusConfigured
import com.superwall.sdk.kmp.internal.ios.interop.SWBConfigurationStatusFailed
import com.superwall.sdk.kmp.internal.ios.interop.SWBConfirmedAssignment
import com.superwall.sdk.kmp.internal.ios.interop.SWBCustomerInfo
import com.superwall.sdk.kmp.internal.ios.interop.SWBObservation
import com.superwall.sdk.kmp.internal.ios.interop.SWBPresentationResult
import com.superwall.sdk.kmp.internal.ios.interop.SWBPurchaseResult
import com.superwall.sdk.kmp.internal.ios.interop.SWBRestorationResult
import com.superwall.sdk.kmp.internal.ios.interop.SWBStoreProduct
import com.superwall.sdk.kmp.internal.ios.interop.SWBSuperwallBridge
import com.superwall.sdk.kmp.internal.mappers.eventTrackingBehaviorFromSWBRaw
import com.superwall.sdk.kmp.internal.mappers.integrationAttributeFromWireName
import com.superwall.sdk.kmp.internal.mappers.integrationAttributeToSWB
import com.superwall.sdk.kmp.internal.mappers.logLevelFromSWB
import com.superwall.sdk.kmp.internal.mappers.logLevelToSWB
import com.superwall.sdk.kmp.internal.mappers.toEntitlementSet
import com.superwall.sdk.kmp.internal.mappers.toModel
import com.superwall.sdk.kmp.internal.mappers.toSWBRaw
import com.superwall.sdk.kmp.internal.mappers.toSWB
import com.superwall.sdk.kmp.models.entitlements.CustomerInfo
import com.superwall.sdk.kmp.models.entitlements.Entitlement
import com.superwall.sdk.kmp.models.entitlements.Entitlements
import com.superwall.sdk.kmp.models.entitlements.SubscriptionStatus
import com.superwall.sdk.kmp.models.events.IntegrationAttribute
import com.superwall.sdk.kmp.models.identity.IdentityOptions
import com.superwall.sdk.kmp.models.options.AdConsent
import com.superwall.sdk.kmp.models.options.ConfigurationStatus
import com.superwall.sdk.kmp.models.options.EventTrackingBehavior
import com.superwall.sdk.kmp.models.options.InterfaceStyle
import com.superwall.sdk.kmp.models.options.LogLevel
import com.superwall.sdk.kmp.models.options.LogScope
import com.superwall.sdk.kmp.models.options.SuperwallOptions
import com.superwall.sdk.kmp.models.paywall.PaywallInfo
import com.superwall.sdk.kmp.models.results.PresentationResult
import com.superwall.sdk.kmp.models.results.PurchaseResult
import com.superwall.sdk.kmp.models.results.RestorationResult
import com.superwall.sdk.kmp.models.store.StoreProduct
import com.superwall.sdk.kmp.models.triggers.ConfirmedAssignment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSNull
import platform.Foundation.create
import platform.UserNotifications.UNNotificationResponse
import platform.Foundation.NSNumber

/**
 * The iOS [SuperwallBridge]: a thin forwarder to the `SWBSuperwallBridge`
 * Swift facade. All semantic work — enum destructuring, the event
 * envelope switch, configure-status derivation — lives in the Swift bridge;
 * this class only converts between common models and the `@objc` envelope
 * types and manages Kotlin-side adapter retention (never rely on
 * ObjC retaining Kotlin-implemented objects).
 *
 * Threading [scope] is the bridge's one internal
 * `Dispatchers.Main.immediate` supervisor scope; adapters use it to deliver
 * SDK→app callbacks on the main thread and to run app→SDK suspend callbacks.
 * Suspend members wrap the facade's completion-handler calls via
 * `suspendCancellableCoroutine` helpers and are main-safe: continuations
 * resume off whatever queue the completion fires on.
 */
internal class IosSuperwallBridge : SuperwallBridge {
    private val swb: SWBSuperwallBridge
        get() = SWBSuperwallBridge.sharedBridge()

    /** One internal supervisor scope per bridge. */
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Strongly retained delegate adapter (installed natively at configure). */
    private var delegateAdapter: DelegateAdapter? = null
    private var delegateInstalled: Boolean = false

    /** Strongly retained for the lifetime of the process once configured. */
    private var purchaseControllerAdapter: PurchaseControllerAdapter? = null

    /**
     * Main-confined strong retention of per-registration handler adapters for
     * each paywall's lifetime; entries are removed by the adapters' terminal
     * callbacks (dismiss with a real close reason, skip, or error). Mutated
     * only on the main thread — additions hop through [scope].
     */
    private val activeHandlers: MutableSet<PresentationHandlerAdapter> = mutableSetOf()

    /**
     * The delegate adapter of the Customer Center on screen, kept until it is
     * dismissed. Only one Customer Center is shown at a time, so a new
     * presentation replaces it (which also drops one whose presentation
     * SuperwallKit refused and so never dismissed). Main-confined.
     */
    private var customerCenterDelegateAdapter: CustomerCenterDelegateAdapter? = null

    /** Retained observation token for the subscription-status subscription. */
    private var subscriptionStatusObservation: SWBObservation? = null

    /** Retained observation token for the configuration-status subscription. */
    private var configurationStatusObservation: SWBObservation? = null

    // ---- Configuration -----------------------------------------------------

    override fun configure(
        apiKey: String,
        purchaseController: PurchaseController?,
        options: SuperwallOptions?,
        completion: (Result<Unit>) -> Unit,
    ) {
        val controllerAdapter = purchaseController?.let { PurchaseControllerAdapter(it, scope, ::logError) }
        purchaseControllerAdapter = controllerAdapter

        swb.configureWithApiKey(
            apiKey,
            options?.toSWB(),
            controllerAdapter,
        ) { status, error ->
            val result = if (status == SWBConfigurationStatusFailed) {
                Result.failure(
                    SuperwallError.ConfigurationFailed(
                        error?.localizedDescription ?: "Superwall configuration failed.",
                    ),
                )
            } else {
                if (status != SWBConfigurationStatusConfigured) {
                    // Post-completion pending: treated as success with a logged
                    // warning.
                    warn("Superwall configuration completed while still pending; treating as success.")
                }
                Result.success(Unit)
            }
            // The facade contract delivers completions on the main thread.
            scope.launch { completion(result) }
        }

        // The native Superwall singleton exists synchronously once configure
        // has been called, so reporting the wrapper and the deferred delegate
        // install are safe now (doing either earlier would hit SuperwallKit's
        // throwaway pre-configure instance and be lost).
        swb.setPlatformWrapper(PLATFORM_WRAPPER, SDK_VERSION)
        installPendingDelegate()
    }

    override fun reset() {
        swb.reset()
    }

    override fun installDelegate(listener: BridgeListener) {
        val current = delegateAdapter
        if (current != null && current.listener === listener) {
            // Idempotent repeat install (repeat configure).
            installPendingDelegate()
            return
        }
        delegateAdapter = DelegateAdapter(listener, scope)
        delegateInstalled = false
        installPendingDelegate()
    }

    private fun installPendingDelegate() {
        val adapter = delegateAdapter ?: return
        if (delegateInstalled) return
        if (!swb.isInitialized()) return
        swb.setDelegate(adapter)
        delegateInstalled = true
    }

    override fun isConfigured(): Boolean = swb.isConfigured()

    override fun isInitialized(): Boolean = swb.isInitialized()

    override fun getConfigurationStatus(): ConfigurationStatus =
        when (swb.configurationStatus()) {
            SWBConfigurationStatusConfigured -> ConfigurationStatus.CONFIGURED
            SWBConfigurationStatusFailed -> ConfigurationStatus.FAILED
            else -> ConfigurationStatus.PENDING
        }

    /**
     * The subscription-status observer emits the current value immediately
     * and then every change — the initial emission closes the pre-attach seed
     * gap. The token is retained for the lifetime of the bridge; delivery
     * thread is irrelevant to the thread-safe flow mutation.
     *
     * Customer info is deliberately NOT observed here: SuperwallKit calls the
     * delegate's `customerInfoDidChange` for every distinct change, and the
     * common `DelegateMultiplexer` already feeds `StreamHolder.customerInfo`
     * from it. Observing `$customerInfo` as well emitted every change twice
     * (plus an extra current value at attach), which Android never did.
     */
    override fun attachStreams(holder: StreamHolder) {
        subscriptionStatusObservation = swb.observeSubscriptionStatus { status ->
            // The cinterop block signature is nullable although the Swift side
            // never emits nil; degrade an unexpected nil to Unknown.
            holder.subscriptionStatus.value = status?.toModel() ?: SubscriptionStatus.Unknown
        }
    }

    /**
     * The observer emits the current status immediately and then every
     * change. Called after configure, when `Superwall.shared` is the real
     * instance. The delivery thread doesn't matter to the thread-safe flow.
     */
    override fun attachConfigurationStatus(holder: StreamHolder) {
        configurationStatusObservation?.cancel()
        configurationStatusObservation =
            swb.observeConfigurationStatus { raw ->
                holder.configurationStatus.value =
                    when (raw) {
                        SWB_CONFIGURATION_STATUS_CONFIGURED -> ConfigurationStatus.CONFIGURED
                        SWB_CONFIGURATION_STATUS_FAILED -> ConfigurationStatus.FAILED
                        else -> ConfigurationStatus.PENDING
                    }
            }
    }

    /** SuperwallKit has no teardown: nothing is torn down. */
    override fun teardown(): Boolean = false

    // ---- Logging -----------------------------------------------------------

    override fun getLogLevel(): LogLevel = logLevelFromSWB(swb.logLevel())

    override fun setLogLevel(level: LogLevel) {
        swb.setLogLevel(logLevelToSWB(level))
    }

    // ---- Identity / attributes ----------------------------------------------

    override fun getUserId(): String = swb.userId()

    override fun isLoggedIn(): Boolean = swb.isLoggedIn()

    override fun identify(
        userId: String,
        options: IdentityOptions?,
    ) {
        swb.identifyWithUserId(userId, options?.toSWB())
    }

    override fun getUserAttributes(): Map<String, Any?> = NSAnySanitizer.fromMap(swb.getUserAttributes())

    override fun setUserAttributes(attributes: Map<String, Any?>) {
        // NSNull values carry the "remove this key" merge semantics across the
        // boundary (NSAnySanitizer.toNSParams converts Kotlin nulls to NSNull).
        swb.setUserAttributes(NSAnySanitizer.toNSParams(attributes))
    }

    override fun setIntegrationAttribute(
        attribute: IntegrationAttribute,
        value: String?,
    ) {
        val swbAttribute = integrationAttributeToSWB(attribute)
        if (swbAttribute == null) {
            warnAndroidOnlyIntegrationAttributes(listOf(attribute))
            return
        }
        swb.setIntegrationAttribute(swbAttribute, value)
    }

    override fun setIntegrationAttributes(attributes: Map<IntegrationAttribute, String?>) {
        val skipped = attributes.keys.filter { integrationAttributeToSWB(it) == null }
        if (skipped.isNotEmpty()) warnAndroidOnlyIntegrationAttributes(skipped)
        val swbAttributes: Map<Any?, Any> = attributes.entries.mapNotNull { (attribute, value) ->
            val swbAttribute = integrationAttributeToSWB(attribute) ?: return@mapNotNull null
            NSNumber(long = swbAttribute) as Any? to (value ?: NSNull())
        }.toMap()
        if (swbAttributes.isNotEmpty()) swb.setIntegrationAttributes(swbAttributes)
    }

    private fun warnAndroidOnlyIntegrationAttributes(attributes: List<IntegrationAttribute>) {
        warn(
            "Integration attributes ${attributes.joinToString()} are Android only; " +
                "SuperwallKit has no counterpart, so they were not set.",
        )
    }

    override fun getIntegrationAttributes(): Map<IntegrationAttribute, String?> {
        val wire = swb.getIntegrationAttributes()
        val result = LinkedHashMap<IntegrationAttribute, String?>()
        for ((key, value) in wire) {
            val name = key as? String ?: continue
            // Wire names without a common counterpart (a provider newer than
            // the wrapper) are skipped.
            val attribute = integrationAttributeFromWireName(name) ?: continue
            result[attribute] = value as? String
        }
        return result
    }

    override suspend fun getDeviceAttributes(): Map<String, Any?> {
        // The cinterop block signature is nullable although the Swift side
        // never passes nil; degrade an unexpected nil to no attributes.
        val attributes = awaitCompletion<Map<Any?, *>?> { swb.getDeviceAttributes(it) }
        return attributes?.let(NSAnySanitizer::fromMap) ?: emptyMap()
    }

    override fun getLocaleIdentifier(): String? = swb.localeIdentifier()

    override fun setLocaleIdentifier(localeIdentifier: String?) {
        swb.setLocaleIdentifier(localeIdentifier)
    }

    // ---- Entitlements / subscription ----------------------------------------

    override fun getEntitlements(): Entitlements = swb.getEntitlements().toModel()

    override suspend fun getEntitlementsByProductIds(productIds: Set<String>): Set<Entitlement> =
        swb.getEntitlementsByProductIds(productIds.toList()).toEntitlementSet()

    override fun getSubscriptionStatus(): SubscriptionStatus = swb.getSubscriptionStatus().toModel()

    override fun setSubscriptionStatus(status: SubscriptionStatus) {
        swb.setSubscriptionStatus(status.toSWB())
    }

    override suspend fun getCustomerInfo(): CustomerInfo =
        // The cinterop block signature is nullable although the Swift side
        // never passes nil; degrade an unexpected nil to an empty customer
        // info rather than crashing.
        awaitCompletion<SWBCustomerInfo?> { swb.getCustomerInfo(it) }?.toModel()
            ?: CustomerInfo(
                subscriptions = emptyList(),
                nonSubscriptions = emptyList(),
                entitlements = emptyList(),
                userId = "",
            )

    override suspend fun refreshCustomerInfo(): CustomerInfo =
        // Nullable-only-in-the-binding, as in getCustomerInfo: an unexpected
        // nil falls back to the cached customer info.
        awaitCompletion<SWBCustomerInfo?> { swb.refreshCustomerInfo(it) }?.toModel()
            ?: getCustomerInfo()

    override fun getGrantedEntitlements(): Set<Entitlement> = swb.getGrantedEntitlements().toEntitlementSet()

    override fun setGrantedEntitlements(entitlements: Set<Entitlement>) {
        swb.setGrantedEntitlementIds(entitlements.map { it.id })
    }

    override fun getAssignments(): Set<ConfirmedAssignment> =
        swb.getAssignments()
            .mapNotNull { (it as? SWBConfirmedAssignment)?.toModel() }
            .toSet()

    override suspend fun confirmAllAssignments(): Set<ConfirmedAssignment> =
        // Nullable-only-in-the-binding: an unexpected nil reads as no assignments.
        awaitCompletion<List<*>?> { swb.confirmAllAssignments(it) }
            .orEmpty()
            .mapNotNull { (it as? SWBConfirmedAssignment)?.toModel() }
            .toSet()

    override suspend fun restorePurchases(): RestorationResult =
        // Nullable-only-in-the-binding: an unexpected nil reads as a failure.
        awaitCompletion<SWBRestorationResult?> { swb.restorePurchases(it) }?.toModel()
            ?: RestorationResult.Failed("Superwall restore completed without a result.")

    override suspend fun purchase(productId: String): PurchaseResult =
        // Nullable-only-in-the-binding: an unexpected nil reads as a failure.
        awaitCompletion<SWBPurchaseResult?> { swb.purchaseWithProductId(productId, it) }?.toModel()
            ?: PurchaseResult.Failed("Superwall purchase completed without a result.")

    override suspend fun getProducts(productIds: Set<String>): Map<String, StoreProduct> =
        // SuperwallKit returns a set of products; key them by identifier like
        // superwall-android does.
        awaitCompletion<List<*>?> { swb.getProductsWithProductIds(productIds.toList(), it) }
            .orEmpty()
            .mapNotNull { (it as? SWBStoreProduct)?.toModel() }
            .associateBy { it.productIdentifier }

    // ---- Presentation --------------------------------------------------------

    override fun registerPlacement(
        placement: String,
        params: Map<String, Any?>?,
        handler: PaywallPresentationHandler?,
        feature: (() -> Unit)?,
    ) {
        val handlerAdapter = handler?.let { userHandler ->
            PresentationHandlerAdapter(userHandler, scope, ::logError) { finished ->
                // Terminal callbacks arrive on the main thread.
                activeHandlers.remove(finished)
            }
        }
        if (handlerAdapter != null) {
            // Retention is main-confined; the launch closure keeps the adapter
            // strongly reachable until the set does.
            scope.launch { activeHandlers.add(handlerAdapter) }
        }

        val wrappedFeature: (() -> Unit)? = feature?.let { block ->
            {
                scope.launch {
                    try {
                        block()
                    } catch (throwable: Throwable) {
                        logError("The register feature block threw an exception", throwable)
                    }
                }
            }
        }

        swb.registerWithPlacement(
            placement,
            params?.let(NSAnySanitizer::toNSParams),
            handlerAdapter,
            wrappedFeature,
        )
    }

    override suspend fun getPresentationResult(
        placement: String,
        params: Map<String, Any?>?,
    ): PresentationResult =
        // Nullable-only-in-the-binding: an unexpected nil degrades to
        // PaywallNotAvailable, matching the mapper's own unknown-case fallback.
        awaitCompletion<SWBPresentationResult?> { completion ->
            swb.getPresentationResultWithPlacement(
                placement,
                params?.let(NSAnySanitizer::toNSParams),
                completion,
            )
        }?.toModel() ?: PresentationResult.PaywallNotAvailable

    override suspend fun dismiss() {
        awaitVoidCompletion { swb.dismiss(it) }
    }

    // dismissForNextPaywall, showAlert, openRestoreOnWeb and the external
    // account id exist publicly in superwall-android only (SuperwallKit keeps
    // its dismissForNextPaywall internal), so these are documented no-ops.

    override suspend fun dismissForNextPaywall() {}

    override fun showAlert(
        title: String?,
        message: String?,
        actionTitle: String?,
        closeActionTitle: String,
        action: (() -> Unit)?,
        onClose: (() -> Unit)?,
    ) {}

    override fun openRestoreOnWeb() {}

    override fun getExternalAccountId(): String? = null

    /**
     * The bridge reports exactly one of a paywall, a skip reason or an error
     * description, on the main thread. A skip or an error goes to [callback]
     * and yields `null`.
     */
    override suspend fun getPaywall(
        placement: String,
        params: Map<String, Any?>?,
        overrides: PaywallOverrides?,
        callback: PaywallViewCallback,
    ): EmbeddedPaywall? {
        val adapter = PaywallViewDelegateAdapter(callback, scope, ::logError)
        @Suppress("UNCHECKED_CAST")
        val productIdsByName = overrides?.productIdsByName?.takeIf { it.isNotEmpty() } as Map<Any?, *>?
        return suspendCancellableCoroutine { continuation ->
            swb.getPaywallWithPlacement(
                placement,
                params?.let(NSAnySanitizer::toNSParams),
                productIdsByName,
                adapter,
            ) { paywall, skippedReason, error ->
                val embedded = paywall?.let { IosEmbeddedPaywall(placement, it, adapter) }
                if (embedded == null) {
                    val reason = skippedReason?.toModel()
                    try {
                        if (reason != null) {
                            callback.onSkip(reason)
                        } else {
                            callback.onError(error ?: "The paywall couldn't be retrieved.")
                        }
                    } catch (throwable: Throwable) {
                        logError("PaywallViewCallback threw an exception", throwable)
                    }
                }
                if (continuation.isActive) continuation.resume(embedded)
            }
        }
    }

    // SuperwallKit observes StoreKit transactions by itself once
    // shouldObservePurchases is on; there is nothing to report by hand.

    override fun observePurchaseStart(productId: String) {}

    override fun observePurchaseError(
        productId: String,
        error: String,
    ) {}

    override fun observePurchaseResult(
        billingResponseCode: Int,
        debugMessage: String,
        purchases: List<ObservedPurchase>,
    ) {}

    // ---- iOS-only members behind SuperwallIos.kt ----------------------------------
    // Not part of SuperwallBridge: they take or return UIKit / GameController objects.

    fun gamepadValueChanged(
        gamepad: GCExtendedGamepad,
        element: GCControllerElement,
    ) {
        swb.gamepadValueChanged(gamepad, element)
    }

    /**
     * The Swift forwarder, which lives as long as the view controller, holds
     * the adapter strongly; no Kotlin-side reference is kept, and dismissal
     * needs no bookkeeping here.
     */
    fun customerCenterViewController(
        configuration: CustomerCenterConfiguration?,
        embedded: Boolean,
        delegate: CustomerCenterDelegate?,
    ): UIViewController =
        // Arrives as `Any`; see SWBEmbeddedPaywall.viewController in the Swift bridge.
        swb.makeCustomerCenterViewControllerWithConfiguration(
            configuration?.toSWB(),
            embedded,
            delegate?.let { CustomerCenterDelegateAdapter(it, scope, ::logError) {} },
        ) as UIViewController

    override fun isPaywallPresented(): Boolean = swb.isPaywallPresented()

    override fun getLatestPaywallInfo(): PaywallInfo? = swb.latestPaywallInfo()?.toModel()

    override fun preloadAllPaywalls() {
        swb.preloadAllPaywalls()
    }

    override fun preloadPaywallsForPlacements(placementNames: Set<String>) {
        swb.preloadPaywallsWithPlacements(placementNames.toList())
    }

    override fun unloadPaywallsForPlacements(placementNames: Set<String>) {
        swb.unloadPaywallsWithPlacements(placementNames.toList())
    }

    override fun unloadAllPaywalls() {
        swb.unloadAllPaywalls()
    }

    override fun handleDeepLink(url: String): Boolean = swb.handleDeepLink(url)

    override fun togglePaywallSpinner(isHidden: Boolean) {
        swb.togglePaywallSpinnerWithIsHidden(isHidden)
    }

    // ---- Customer Center --------------------------------------------------------

    override fun presentCustomerCenter(
        configuration: CustomerCenterConfiguration?,
        delegate: CustomerCenterDelegate?,
        onDismiss: (() -> Unit)?,
    ) {
        val adapter = delegate?.let {
            CustomerCenterDelegateAdapter(it, scope, ::logError) { dismissed ->
                if (customerCenterDelegateAdapter === dismissed) customerCenterDelegateAdapter = null
            }
        }
        scope.launch { customerCenterDelegateAdapter = adapter }

        val wrappedOnDismiss: (() -> Unit)? = onDismiss?.let { block ->
            {
                scope.launch {
                    try {
                        block()
                    } catch (throwable: Throwable) {
                        logError("The presentCustomerCenter onDismiss block threw an exception", throwable)
                    }
                }
            }
        }

        swb.presentCustomerCenterWithConfiguration(configuration?.toSWB(), adapter, wrappedOnDismiss)
    }

    override suspend fun dismissCustomerCenter() {
        awaitVoidCompletion { swb.dismissCustomerCenter(it) }
    }

    // ---- Products / misc ------------------------------------------------------

    override fun getOverrideProductsByName(): Map<String, String>? =
        swb.overrideProductsByName()?.entries?.mapNotNull { (key, value) ->
            val name = key as? String ?: return@mapNotNull null
            val productId = value as? String ?: return@mapNotNull null
            name to productId
        }?.toMap()

    override fun setOverrideProductsByName(overrideProducts: Map<String, String>?) {
        @Suppress("UNCHECKED_CAST")
        swb.setOverrideProductsByName(overrideProducts as Map<Any?, *>?)
    }

    override fun setInterfaceStyle(style: InterfaceStyle?) {
        swb.setInterfaceStyle(style.toSWB())
    }

    override fun getAdConsent(): AdConsent? = swb.adConsent()?.toModel()

    override fun setAdConsent(consent: AdConsent) {
        swb.setAdConsent(consent.toSWB())
    }

    override fun refreshConfiguration() {
        swb.refreshConfiguration()
    }

    override fun getEventTrackingBehavior(): EventTrackingBehavior =
        eventTrackingBehaviorFromSWBRaw(swb.eventTrackingBehaviorRawValue())

    override fun setEventTrackingBehavior(behavior: EventTrackingBehavior) {
        swb.setEventTrackingBehaviorRawValue(behavior.toSWBRaw())
    }

    override fun cancelAllScheduledNotifications() {
        swb.cancelAllScheduledNotifications()
    }

    // SuperwallKit (4.20.1+) takes the APNs token as Data and the opened
    // notification as a UNNotificationResponse, not superwall-android's FCM
    // token string and data map, so those two overloads are no-ops here.

    override fun setPushToken(token: String) {}

    override fun setPushToken(deviceToken: ByteArray) {
        swb.setPushToken(deviceToken.toNSData())
    }

    override fun setNotificationsEnabled(enabled: Boolean) {
        if (enabled) {
            swb.optInToNotifications()
        } else {
            swb.optOutOfNotifications()
        }
    }

    override fun handleNotificationOpen(data: Map<String, String>) {}

    /** Backs the iOS-only `Superwall.handleNotificationResponse` accessor. */
    fun handleNotificationResponse(response: UNNotificationResponse) {
        swb.handleNotificationResponse(response)
    }

    override fun enableExperimentalDeviceVariables(enabled: Boolean) {
        // The SWB facade exposes no post-configure toggle: on iOS the option is
        // applied at configure via SWBSuperwallOptions.enableExperimentalDeviceVariables,
        // so this member is a documented no-op here.
    }

    override suspend fun consume(purchaseToken: String): String =
        // Documented iOS no-op in the bridge: echoes the token back. The
        // cinterop block signature is nullable although the Swift side never
        // passes nil; an unexpected nil echoes the input token directly.
        awaitCompletion<String?> { swb.consumeWithPurchaseToken(purchaseToken, it) }
            ?: purchaseToken

    // ---- Internals ------------------------------------------------------------

    /**
     * Routes an exception caught from app code (purchase controller,
     * presentation handler, feature block) to the app's `handleLog` at
     * [LogLevel.ERROR], like the Android bridge, with the console as the last
     * resort. Only forwarded when a user delegate is set.
     */
    private fun logError(
        message: String,
        error: Throwable?,
    ) {
        val detail = error?.let { it.message ?: it.toString() }
        println("[Superwall] $message" + (detail?.let { ": $it" } ?: ""))
        val listener = delegateAdapter?.listener?.takeIf { it.forwardsToUserDelegate } ?: return
        scope.launch {
            try {
                listener.handleLog(
                    level = LogLevel.ERROR,
                    scope = LogScope.SUPERWALL_CORE,
                    message = message,
                    info = null,
                    error = detail,
                )
            } catch (throwable: Throwable) {
                println("[Superwall] handleLog forwarding failed: $throwable")
            }
        }
    }

    companion object {
        /** Guard-exempt, like the other introspection members: `null` before configure. */
        fun presentedPaywallViewController(): UIViewController? =
            SWBSuperwallBridge.sharedBridge().presentedPaywallViewController() as? UIViewController
    }

    /** Routes a bridge-level warning through the installed listener when present. */
    private fun warn(message: String) {
        val listener = delegateAdapter?.listener
        if (listener != null) {
            scope.launch {
                listener.handleLog(
                    level = LogLevel.WARN,
                    scope = LogScope.SUPERWALL_CORE,
                    message = message,
                    info = null,
                    error = null,
                )
            }
        } else {
            println("[Superwall] $message")
        }
    }
}

@OptIn(kotlinx.cinterop.BetaInteropApi::class)
private fun ByteArray.toNSData(): NSData {
    // addressOf(0) needs an element to point at, so an empty array is built directly.
    if (isEmpty()) return NSData()
    return usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }
}
