package com.superwall.sdk.kmp

import com.superwall.sdk.kmp.internal.DelegateMultiplexer
import com.superwall.sdk.kmp.internal.StreamHolder
import com.superwall.sdk.kmp.internal.SuperwallBridge
import com.superwall.sdk.kmp.internal.createSuperwallBridge
import com.superwall.sdk.kmp.models.customercenter.CustomerCenterConfiguration
import com.superwall.sdk.kmp.models.entitlements.CustomerInfo
import com.superwall.sdk.kmp.models.entitlements.Entitlement
import com.superwall.sdk.kmp.models.entitlements.Entitlements
import com.superwall.sdk.kmp.models.entitlements.SubscriptionStatus
import com.superwall.sdk.kmp.models.events.IntegrationAttribute
import com.superwall.sdk.kmp.models.events.SuperwallEventInfo
import com.superwall.sdk.kmp.models.identity.IdentityOptions
import com.superwall.sdk.kmp.models.options.AdConsent
import com.superwall.sdk.kmp.models.options.ConfigurationStatus
import com.superwall.sdk.kmp.models.options.EventTrackingBehavior
import com.superwall.sdk.kmp.models.options.InterfaceStyle
import com.superwall.sdk.kmp.models.options.LogLevel
import com.superwall.sdk.kmp.models.options.LogScope
import com.superwall.sdk.kmp.models.options.SuperwallOptions
import com.superwall.sdk.kmp.models.paywall.PaywallInfo
import com.superwall.sdk.kmp.models.paywall.PaywallOverrides
import com.superwall.sdk.kmp.models.results.PresentationResult
import com.superwall.sdk.kmp.models.results.PurchaseResult
import com.superwall.sdk.kmp.models.results.RestorationResult
import com.superwall.sdk.kmp.models.store.ObservedPurchase
import com.superwall.sdk.kmp.models.store.StoreProduct
import com.superwall.sdk.kmp.models.triggers.ConfirmedAssignment
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The primary class for integrating Superwall into your application.
 *
 * Call [configure] (or [configureAndAwait]) as early as possible in your app's
 * lifecycle, then use the instance members to identify users, register
 * placements, and observe subscription state. The API is identical on Android
 * and iOS — no `Context` parameter is needed on Android (the SDK's
 * androidx.startup initializer captures the `Application`).
 *
 * **Pre-configure access:** there is no call queue. Every member throws
 * [SuperwallError.NotConfigured] when invoked before [configure], with these
 * deliberate exemptions: [configure]/[configureAndAwait], [handleDeepLink]
 * (deep-link cold start is its primary use), the introspection members
 * [isConfigured], [isInitialized], and [configurationStatus], the stream
 * accessors [subscriptionStatusFlow], [customerInfoFlow], [eventsFlow] and
 * [configurationStatusFlow] (common-owned,
 * pre-seeded flows), and the [delegate] property (stored immediately;
 * installed natively at configure). Use [configureAndAwait] or gate on
 * [isConfigured] to order calls.
 *
 * **Threading:** presentation-handler closures, `feature` lambdas, and
 * configure completions are delivered on the main thread — they gate UI, so
 * the guarantee is worth its cost. [SuperwallDelegate] callbacks are NOT
 * forced onto main: they arrive on the native SDK's own calling thread, which
 * puts the paywall-lifecycle hooks on main and the analytics-shaped ones on a
 * background thread on Android (see [SuperwallDelegate] for the split and what
 * it asks of your implementation). Flow collection runs wherever you collect
 * it. All `suspend` functions are main-safe and callable from any dispatcher.
 */
public object Superwall {
    /** Test seam: commonTest FakeBridge contract tests inject here; `null` in production. */
    private var bridgeOverride: SuperwallBridge? = null

    /** The platform bridge, created lazily on first use. */
    private val defaultBridge: SuperwallBridge by lazy { createSuperwallBridge() }

    private val bridge: SuperwallBridge
        get() = bridgeOverride ?: defaultBridge

    /** Owns the public flows and the internal bridge coroutine scope. */
    private var streams: StreamHolder = StreamHolder()

    /** The always-installed native delegate: feeds [streams] and forwards to [delegate]. */
    private var multiplexer: DelegateMultiplexer = DelegateMultiplexer(streams)

    /** Whether [configure] has been invoked (the pre-configure guard's gate). */
    private var configureCalled: Boolean = false

    /** The first configure call's outcome, once delivered. */
    private var configureResult: Result<Unit>? = null

    private var configureGeneration: Int = 0

    /** The first configure call's own completion, while its outcome is in flight. */
    private var inFlightConfigureCompletion: ((Result<Unit>) -> Unit)? = null

    /** Completions from repeat configure calls made while the first is in flight. */
    private val pendingConfigureCompletions: MutableList<(Result<Unit>) -> Unit> = mutableListOf()

    // ---- Configuration -------------------------------------------------------

    /**
     * Configures a shared instance of Superwall for use in your app.
     *
     * Call this as soon as possible in your app's lifecycle. The call is
     * fire-and-forget; [completion] is invoked on the main thread with the
     * real configuration outcome (success, or failure with
     * [SuperwallError.ConfigurationFailed] — e.g. an invalid API key).
     * For suspend-style ordering, use [configureAndAwait].
     *
     * A second `configure` call is a **no-op**: a warning is logged via the
     * delegate's `handleLog`, no options/controller are re-installed, and its
     * [completion] is invoked immediately with the first call's outcome (or
     * queued behind the in-flight first call).
     *
     * @param apiKey Your Public API Key from the Superwall dashboard settings.
     * @param purchaseController An optional [PurchaseController] that handles
     * all purchasing and restoring yourself; `null` lets Superwall handle
     * purchases and subscription state automatically.
     * @param options An optional [SuperwallOptions] to customize paywall
     * appearance and behavior.
     * @param completion Invoked on the main thread when configuration
     * completes, with the configuration outcome.
     */
    public fun configure(
        apiKey: String,
        purchaseController: PurchaseController? = null,
        options: SuperwallOptions? = null,
        completion: ((Result<Unit>) -> Unit)? = null,
    ) {
        if (configureCalled) {
            multiplexer.handleLog(
                level = LogLevel.WARN,
                scope = LogScope.SUPERWALL_CORE,
                message = "Superwall.configure was called more than once. " +
                    "The repeat call is ignored; options and purchase controller are not re-installed.",
                info = null,
                error = null,
            )
            if (completion != null) {
                val delivered = configureResult
                if (delivered != null) completion(delivered) else pendingConfigureCompletions += completion
            }
            return
        }
        configureCalled = true
        // Install the multiplexer before configuring so no delegate event is
        // missed; the bridge's install is idempotent and may defer the native
        // installation until its SDK singleton exists.
        bridge.installDelegate(multiplexer)
        // Counts configure calls so a completion that arrives after a
        // teardown() and a second configure can't overwrite the newer outcome.
        val generation = ++configureGeneration
        inFlightConfigureCompletion = completion
        bridge.configure(apiKey, purchaseController, options) { result ->
            if (generation != configureGeneration) return@configure
            inFlightConfigureCompletion = null
            configureResult = result
            if (result.isSuccess) {
                if (options?.enableExperimentalDeviceVariables == true) {
                    bridge.enableExperimentalDeviceVariables(true)
                }
                // Lazily attach the native sources to the common-owned flows;
                // idempotent so a repeat configure never wires duplicates.
                streams.attach(bridge)
            }
            completion?.invoke(result)
            val queued = pendingConfigureCompletions.toList()
            pendingConfigureCompletions.clear()
            queued.forEach { it(result) }
        }
        // After configure returns the native singleton exists, still pending.
        bridge.attachConfigurationStatus(streams)
    }

    /**
     * Suspend twin of [configure] — resumes when the native SDK reports
     * configuration complete, throwing [SuperwallError.ConfigurationFailed]
     * on failure.
     *
     * This is the sanctioned ordering tool: there is no pre-configure call
     * queue, so await this before calling other SDK members.
     *
     * @param apiKey Your Public API Key from the Superwall dashboard settings.
     * @param purchaseController An optional [PurchaseController] that handles
     * all purchasing and restoring yourself.
     * @param options An optional [SuperwallOptions] to customize paywall
     * appearance and behavior.
     */
    public suspend fun configureAndAwait(
        apiKey: String,
        purchaseController: PurchaseController? = null,
        options: SuperwallOptions? = null,
    ) {
        val outcome = CompletableDeferred<Result<Unit>>()
        configure(apiKey, purchaseController, options) { outcome.complete(it) }
        outcome.await().getOrThrow()
    }

    /**
     * The delegate that handles Superwall lifecycle events; `null` clears it.
     *
     * Guard-exempt: may be set before [configure] — the value is stored
     * immediately and installed into the native SDK at configure. Setting or
     * clearing it never uninstalls the SDK's internal delegate, so the event
     * flows stay live regardless.
     */
    public var delegate: SuperwallDelegate?
        get() = multiplexer.userDelegate
        set(value) {
            multiplexer.userDelegate = value
        }

    /**
     * The current configuration status of the SDK: `PENDING`, `CONFIGURED`,
     * or `FAILED`. Guard-exempt — callable before [configure].
     */
    public val configurationStatus: ConfigurationStatus
        get() = bridge.getConfigurationStatus()

    /**
     * The configuration status as a flow: the current status first, then
     * every change, e.g. `FAILED` and later `CONFIGURED` when a retry
     * succeeds. `PENDING` until [configure] is called. Guard-exempt:
     * collectable before [configure].
     */
    public val configurationStatusFlow: StateFlow<ConfigurationStatus>
        get() = streams.configurationStatus.asStateFlow()

    /**
     * Whether [configure] has completed successfully.
     * Guard-exempt — callable before [configure].
     */
    public val isConfigured: Boolean
        get() = bridge.isConfigured()

    /**
     * Whether the native SDK singleton has been initialized.
     * Guard-exempt — callable before [configure].
     */
    public val isInitialized: Boolean
        get() = bridge.isInitialized()

    /**
     * Resets the `userId`, on-device paywall assignments, and data stored by
     * Superwall.
     */
    public fun reset() {
        requireConfigured().reset()
    }

    /**
     * Tears the SDK down so that [configure] can be called again, for
     * development setups that reload the app's code in a running process.
     * Don't use it in production as a way to reset; use [reset].
     *
     * Android only. It resets user data, assignments and caches, destroys the
     * cached paywalls, and lifts the "configure runs once" rule: the next
     * [configure] installs its options and purchase controller again.
     * [delegate] and the flows are kept. On iOS, where SuperwallKit can't be
     * torn down, it does nothing and returns `false`.
     *
     * A [configure] still in flight completes with
     * [SuperwallError.ConfigurationFailed] (so [configureAndAwait] throws it),
     * and its late native outcome is ignored.
     *
     * @return Whether the SDK was torn down.
     */
    public fun teardown(): Boolean {
        val bridge = requireConfigured()
        if (!bridge.teardown()) return false
        configureCalled = false
        configureResult = null
        // A configure still in flight belongs to the instance that is gone: its
        // native outcome is dropped, but whoever waits on it (configureAndAwait
        // included) is released with a failure rather than left hanging.
        configureGeneration++
        val abandoned = listOfNotNull(inFlightConfigureCompletion) + pendingConfigureCompletions
        inFlightConfigureCompletion = null
        pendingConfigureCompletions.clear()
        streams.detach()
        if (abandoned.isNotEmpty()) {
            val failure = Result.failure<Unit>(
                SuperwallError.ConfigurationFailed("Superwall was torn down before configuration finished."),
            )
            abandoned.forEach { it(failure) }
        }
        return true
    }

    // ---- Identity / attributes ------------------------------------------------

    /** The current user's id — Superwall's generated alias until [identify] is called. */
    public val userId: String
        get() = requireConfigured().getUserId()

    /** Whether the user is logged in to Superwall via [identify]. */
    public val isLoggedIn: Boolean
        get() = requireConfigured().isLoggedIn()

    /**
     * Creates an account with Superwall by linking [userId] to Superwall's
     * automatically generated alias.
     *
     * Call this as soon as you have a user id, e.g. right after log in or
     * sign up.
     *
     * @param userId Your user's unique identifier.
     * @param options An optional [IdentityOptions] controlling how
     * identification is handled, e.g. waiting for restored paywall assignments.
     */
    public fun identify(
        userId: String,
        options: IdentityOptions? = null,
    ) {
        requireConfigured().identify(userId, options)
    }

    /**
     * A snapshot of the current user's attributes.
     *
     * Deliberately NOT symmetric with [setUserAttributes], which merges rather
     * than replaces — set-then-get identity does not hold.
     */
    public val userAttributes: Map<String, Any?>
        get() = requireConfigured().getUserAttributes()

    /**
     * Sets user attributes for use in audience filters and on paywalls.
     *
     * **Merge semantics** (native behavior on both platforms): [attributes]
     * are MERGED into the existing attributes; a `null` value REMOVES that
     * key; absent keys are left untouched. This is a method rather than a
     * `var` precisely because it does not replace the whole map.
     *
     * Values may be `String`, `Boolean`, `Long`, `Double`, `List`, `Map`, or
     * `Set`; anything else is stringified.
     *
     * @param attributes The attributes to merge into the user's attributes.
     */
    public fun setUserAttributes(attributes: Map<String, Any?>) {
        requireConfigured().setUserAttributes(attributes)
    }

    /**
     * Sets a single attribute for third-party integrations.
     *
     * Use this to sync user identifiers from your analytics and attribution
     * providers with Superwall for better tracking and attribution.
     *
     * @param attribute The [IntegrationAttribute] key specifying the provider.
     * @param value The value to associate with the attribute; `null` removes it.
     */
    public fun setIntegrationAttribute(
        attribute: IntegrationAttribute,
        value: String?,
    ) {
        requireConfigured().setIntegrationAttribute(attribute, value)
    }

    /**
     * Sets multiple attributes for third-party integrations at once.
     *
     * @param attributes A map of [IntegrationAttribute] keys to their values;
     * a `null` value removes that attribute.
     */
    public fun setIntegrationAttributes(attributes: Map<IntegrationAttribute, String?>) {
        requireConfigured().setIntegrationAttributes(attributes)
    }

    /** A snapshot of the currently set third-party integration attributes. */
    public val integrationAttributes: Map<IntegrationAttribute, String?>
        get() = requireConfigured().getIntegrationAttributes()

    /**
     * The device attributes Superwall tracks, usable in audience filters.
     *
     * @return A map of device attribute names to their current values.
     */
    public suspend fun getDeviceAttributes(): Map<String, Any?> = requireConfigured().getDeviceAttributes()

    /**
     * The locale identifier used by the SDK, or `null` when following the
     * device locale. Set to override (e.g. `"en_GB"`); set `null` to restore
     * the device locale.
     */
    public var localeIdentifier: String?
        get() = requireConfigured().getLocaleIdentifier()
        set(value) {
            requireConfigured().setLocaleIdentifier(value)
        }

    /**
     * The log level, determining which logs are printed and forwarded to
     * `SuperwallDelegate.handleLog`. Typed end-to-end — note the Swift
     * `.none` gotcha maps to [LogLevel.NONE].
     */
    public var logLevel: LogLevel
        get() = requireConfigured().getLogLevel()
        set(value) {
            requireConfigured().setLogLevel(value)
        }

    /**
     * Which events the SDK sends to Superwall, changeable at any time after
     * [configure] — for example set [EventTrackingBehavior.NONE] when the user
     * declines data collection in a consent flow. The initial value comes from
     * `SuperwallOptions.eventTrackingBehavior`.
     */
    public var eventTrackingBehavior: EventTrackingBehavior
        get() = requireConfigured().getEventTrackingBehavior()
        set(value) {
            requireConfigured().setEventTrackingBehavior(value)
        }

    /**
     * The user's [AdConsent] as the app set it, with
     * `SuperwallOptions.adConsent` or [setAdConsent], or `null` while it
     * hasn't set one (the SDK then uses a TCF consent banner's stored answer,
     * or treats both as granted). See [AdConsent] for how it's reported.
     */
    public val adConsent: AdConsent?
        get() = requireConfigured().getAdConsent()

    /**
     * Sets the user's consent for how their data is used for advertising,
     * e.g. from your consent flow. It takes precedence over a TCF consent
     * banner's stored answer from then on.
     *
     * @param consent The user's [AdConsent].
     */
    public fun setAdConsent(consent: AdConsent) {
        requireConfigured().setAdConsent(consent)
    }

    // ---- Entitlements / subscription --------------------------------------------

    /**
     * An immutable snapshot of the entitlements available to the user
     * (active/inactive/all/web). To filter by product ids via the native SDK,
     * use [getEntitlementsByProductIds].
     */
    public val entitlements: Entitlements
        get() = requireConfigured().getEntitlements()

    /**
     * The entitlements associated with the given product ids, resolved by the
     * native SDK on both platforms.
     *
     * @param productIds The store product ids to look up.
     * @return The entitlements granted by those products.
     */
    public suspend fun getEntitlementsByProductIds(productIds: Set<String>): Set<Entitlement> =
        requireConfigured().getEntitlementsByProductIds(productIds)

    /**
     * Entitlements granted outside of the store, such as by your own server.
     * They are merged into the user's entitlements and subscription status.
     *
     * Each assignment replaces the previous set; assign an empty set to revoke.
     * The set persists across app launches, [reset] and [identify], so set it
     * again after either if the new user shouldn't inherit it. Only each
     * entitlement's `id` is used.
     *
     * @platform iOS — on Android this is always empty and setting it does
     * nothing.
     */
    public var grantedEntitlements: Set<Entitlement>
        get() = requireConfigured().getGrantedEntitlements()
        set(value) {
            requireConfigured().setGrantedEntitlements(value)
        }

    /**
     * The current subscription status of the user, synchronously.
     *
     * Set this only when using a custom [PurchaseController] — otherwise
     * Superwall manages it automatically. For reactive observation, collect
     * [subscriptionStatusFlow].
     */
    public var subscriptionStatus: SubscriptionStatus
        get() = requireConfigured().getSubscriptionStatus()
        set(value) {
            requireConfigured().setSubscriptionStatus(value)
        }

    /**
     * A [StateFlow] of the user's subscription status.
     *
     * Guard-exempt: collectable before [configure], seeded with
     * [SubscriptionStatus.Unknown]; the native source is attached at
     * configure-complete. Emissions are delivered on the main thread.
     */
    public val subscriptionStatusFlow: StateFlow<SubscriptionStatus>
        get() = streams.subscriptionStatus.asStateFlow()

    /**
     * The id superwall-android passes to Google Play as the obfuscated
     * account id of the user's purchases. Android only; `null` on iOS.
     */
    public val externalAccountId: String?
        get() = requireConfigured().getExternalAccountId()

    /**
     * Every Superwall event as a [Flow], an alternative to
     * [SuperwallDelegate.handleSuperwallEvent] that works without a delegate.
     *
     * Guard-exempt: collectable before [configure]. No replay: only events
     * tracked while you are collecting are emitted.
     */
    public val eventsFlow: Flow<SuperwallEventInfo>
        get() = streams.events.asSharedFlow()

    /**
     * A [Flow] of customer info changes: one emission each time the native
     * SDK reports a change, on both platforms.
     *
     * Guard-exempt: collectable before [configure]; it has nothing to emit
     * until the native source is attached at configure-complete. No replay —
     * use [getCustomerInfo] for the current value.
     */
    public val customerInfoFlow: Flow<CustomerInfo>
        get() = streams.customerInfo.asSharedFlow()

    /**
     * The latest subscription and entitlement info about the customer, read
     * from the native SDK.
     *
     * @return The customer's latest [CustomerInfo].
     */
    public suspend fun getCustomerInfo(): CustomerInfo = requireConfigured().getCustomerInfo()

    /**
     * Fetches fresh customer info from the store and Superwall, then returns
     * it. On Android, which has no refresh, this returns the same as
     * [getCustomerInfo].
     *
     * @return The customer's latest [CustomerInfo].
     */
    public suspend fun refreshCustomerInfo(): CustomerInfo = requireConfigured().refreshCustomerInfo()

    /**
     * Confirms all unconfirmed experiment assignments and returns them.
     *
     * @return The set of all confirmed assignments.
     */
    public suspend fun confirmAllAssignments(): Set<ConfirmedAssignment> = requireConfigured().confirmAllAssignments()

    /**
     * The experiment assignments made so far, without confirming the rest
     * (unlike [confirmAllAssignments]).
     *
     * @return The set of stored assignments.
     */
    public fun getAssignments(): Set<ConfirmedAssignment> = requireConfigured().getAssignments()

    /**
     * Restores purchases via the native SDK (or your [PurchaseController], if
     * one was supplied at [configure]).
     *
     * @return The [RestorationResult] — restoration failure stays in the
     * domain type and does not throw.
     */
    public suspend fun restorePurchases(): RestorationResult = requireConfigured().restorePurchases()

    /**
     * Purchases a product through Superwall without showing a paywall. The
     * purchase shows up on the Superwall dashboard like a paywall purchase.
     *
     * With a [PurchaseController], the controller makes the purchase, as for a
     * paywall. On iOS this can't be used together with
     * `SuperwallOptions.shouldObservePurchases`: SuperwallKit returns
     * [PurchaseResult.Cancelled] then.
     *
     * @param productId The store product identifier. On Android, pass
     * `productId:basePlanId:offerId` to pick a base plan or offer, as in the
     * Superwall dashboard.
     * @return The [PurchaseResult]. A product the store doesn't know, or any
     * other failure, is [PurchaseResult.Failed] rather than a thrown error.
     */
    public suspend fun purchase(productId: String): PurchaseResult = requireConfigured().purchase(productId)

    /**
     * Fetches products from the store without showing a paywall, e.g. to show
     * their prices in your own UI.
     *
     * @param productIds The store product identifiers (on Android,
     * optionally `productId:basePlanId:offerId`).
     * @return The products keyed by the identifier they were requested with.
     * Identifiers the store doesn't know are left out.
     */
    public suspend fun getProducts(productIds: Set<String>): Map<String, StoreProduct> =
        requireConfigured().getProducts(productIds)

    // ---- Presentation -----------------------------------------------------------

    /**
     * Registers a placement to access a feature, potentially presenting a
     * paywall first depending on your campaign settings.
     *
     * Fire-and-forget, matching the native SDKs. Each call retains its own
     * [handler] and [feature] until the presentation concludes; all callbacks
     * are delivered on the main thread.
     *
     * @param placement The name of the placement, as defined in a campaign on
     * the Superwall dashboard.
     * @param params Optional parameters usable in audience filters and on the
     * paywall (String/Boolean/Long/Double/List/Map/Set values; anything else
     * is stringified).
     * @param handler An optional [PaywallPresentationHandler] whose closures
     * provide status updates for the paywall.
     * @param feature An optional closure containing the feature to gate:
     * executed per the paywall's feature-gating behavior (immediately when no
     * paywall shows, or after purchase/restore when gated).
     */
    public fun register(
        placement: String,
        params: Map<String, Any?>? = null,
        handler: PaywallPresentationHandler? = null,
        feature: (() -> Unit)? = null,
    ) {
        requireConfigured().registerPlacement(placement, params, handler, feature)
    }

    /**
     * Previews the result of registering [placement] without presenting a
     * paywall, e.g. to modify UI ahead of time.
     *
     * @param placement The name of the placement.
     * @param params Optional parameters usable in audience filters.
     * @return The [PresentationResult] describing what registering would do.
     */
    public suspend fun getPresentationResult(
        placement: String,
        params: Map<String, Any?>? = null,
    ): PresentationResult = requireConfigured().getPresentationResult(placement, params)

    /** Dismisses the presented paywall, if one exists, resuming when done. */
    public suspend fun dismiss() {
        requireConfigured().dismiss()
    }

    /**
     * Dismisses the presented paywall, if one exists, in order to present a
     * different one: the paywall closes with the "for next paywall" close
     * reason, so the feature block of its `register` call doesn't run.
     *
     * Android only. A no-op on iOS, where SuperwallKit keeps this internal.
     */
    public suspend fun dismissForNextPaywall() {
        requireConfigured().dismissForNextPaywall()
    }

    /**
     * Shows an alert over the presented paywall. Does nothing when no paywall
     * is presented.
     *
     * Android only. A no-op on iOS, where SuperwallKit has no public
     * counterpart.
     *
     * @param title The alert's title.
     * @param message The alert's message.
     * @param actionTitle The title of the action button; `null` shows only the close button.
     * @param closeActionTitle The title of the close button.
     * @param action Called on the main thread when the user taps the action button.
     * @param onClose Called on the main thread when the user taps the close button.
     */
    public fun showAlert(
        title: String? = null,
        message: String? = null,
        actionTitle: String? = null,
        closeActionTitle: String = "Done",
        action: (() -> Unit)? = null,
        onClose: (() -> Unit)? = null,
    ) {
        requireConfigured().showAlert(title, message, actionTitle, closeActionTitle, action, onClose)
    }

    /**
     * Opens the page where a user restores purchases made on the web, in the
     * current activity. Does nothing when the configuration has no such page.
     *
     * Android only. A no-op on iOS.
     */
    public fun openRestoreOnWeb() {
        requireConfigured().openRestoreOnWeb()
    }

    /**
     * Retrieves the paywall for [placement] for you to show inside your own
     * UI, instead of having Superwall present it. The remotely configured
     * presentation style is ignored: where and how it appears is up to you.
     *
     * Returns `null` when there is nothing to show; [callback] then gets
     * [PaywallViewCallback.onSkip] or [PaywallViewCallback.onError].
     * Otherwise put the paywall on screen through the platform accessor
     * (`paywall.view` on Android, `paywall.viewController` on iOS), and call
     * [EmbeddedPaywall.destroy] when you are done with it.
     *
     * On Android the paywall is tied to the activity that is in the
     * foreground when this is called. superwall-android shares one view per
     * paywall, not per placement: retrieving a paywall that another
     * [EmbeddedPaywall] is showing moves it here, and the other one's callback
     * gets [PaywallViewCallback.onError].
     *
     * @param placement The name of the placement, as defined on the Superwall dashboard.
     * @param params Optional parameters to pass with the placement, usable in audience filters.
     * @param paywallOverrides Optional overrides for this paywall, e.g. its products.
     * @param callback Receives the paywall's events, on the main thread.
     */
    public suspend fun getPaywall(
        placement: String,
        params: Map<String, Any?>? = null,
        paywallOverrides: PaywallOverrides? = null,
        callback: PaywallViewCallback,
    ): EmbeddedPaywall? = requireConfigured().getPaywall(placement, params, paywallOverrides, callback)

    /** Whether a paywall is currently being presented. */
    public val isPaywallPresented: Boolean
        get() = requireConfigured().isPaywallPresented()

    /** Info about the most recently presented paywall, or `null` if none. */
    public val latestPaywallInfo: PaywallInfo?
        get() = requireConfigured().getLatestPaywallInfo()

    /**
     * Preloads all paywalls the user may see, per campaign audience filters.
     * Use with `SuperwallOptions.paywalls.shouldPreload = false` to control
     * preload timing yourself.
     */
    public fun preloadAllPaywalls() {
        requireConfigured().preloadAllPaywalls()
    }

    /**
     * Preloads the paywalls the user may see for the given placement names.
     *
     * @param placementNames The placement names whose paywalls to preload.
     */
    public fun preloadPaywalls(placementNames: Set<String>) {
        requireConfigured().preloadPaywallsForPlacements(placementNames)
    }

    /**
     * Unloads the preloaded paywalls of the given placement names, freeing the
     * memory they use. An unloaded paywall loads again the next time it's
     * preloaded or presented, and a paywall that's on screen stays loaded.
     * While `SuperwallOptions.paywalls.shouldPreload` is `true`, the SDK
     * preloads them again by itself, such as when the config refreshes.
     *
     * iOS only: superwall-android has no way to unload paywalls, so this does
     * nothing on Android.
     *
     * @param placementNames The placement names whose paywalls to unload.
     */
    public fun unloadPaywalls(placementNames: Set<String>) {
        requireConfigured().unloadPaywallsForPlacements(placementNames)
    }

    /**
     * Unloads every preloaded paywall, freeing the memory they use. A paywall
     * that's on screen stays loaded. See [unloadPaywalls].
     *
     * iOS only: does nothing on Android.
     */
    public fun unloadAllPaywalls() {
        requireConfigured().unloadAllPaywalls()
    }

    /**
     * Toggles the loading spinner on the currently presented paywall.
     *
     * @param isHidden `true` hides the spinner; `false` shows it.
     */
    public fun togglePaywallSpinner(isHidden: Boolean) {
        requireConfigured().togglePaywallSpinner(isHidden)
    }

    /**
     * Handles a deep link to preview paywalls or redeem web-checkout codes.
     *
     * Guard-EXEMPT: callable before/around [configure] on both platforms —
     * deep-link cold start is its primary use.
     *
     * @param url The deep-link URL as a string.
     * @return Whether the SDK handled the deep link.
     */
    public fun handleDeepLink(url: String): Boolean = bridge.handleDeepLink(url)

    // ---- Customer Center --------------------------------------------------------

    /**
     * Presents the Customer Center, a self-service screen where users can view
     * and restore their purchases, manage, cancel or change a subscription,
     * request a refund and contact support.
     *
     * Only one Customer Center is shown at a time: calling this while one is
     * presented does nothing. Callable from any thread; it presents on the
     * main thread.
     *
     * @param configuration The screens and actions to show; `null` uses
     * `SuperwallOptions.customerCenter`, or the default configuration.
     * @param delegate Receives Customer Center events until it is dismissed.
     * @param onDismiss Called on the main thread after it is dismissed, or
     * straight away when it could not be shown.
     */
    public fun presentCustomerCenter(
        configuration: CustomerCenterConfiguration? = null,
        delegate: CustomerCenterDelegate? = null,
        onDismiss: (() -> Unit)? = null,
    ) {
        requireConfigured().presentCustomerCenter(configuration, delegate, onDismiss)
    }

    /**
     * Dismisses the Customer Center presented with [presentCustomerCenter],
     * resuming once it has gone. Does nothing if none is presented.
     */
    public suspend fun dismissCustomerCenter() {
        requireConfigured().dismissCustomerCenter()
    }

    // ---- Products / misc ------------------------------------------------------

    /**
     * Globally overrides products by product name for all paywalls, e.g.
     * `mapOf("primary" to "my_product_id")`; `null` clears the overrides.
     */
    public var overrideProductsByName: Map<String, String>?
        get() = requireConfigured().getOverrideProductsByName()
        set(value) {
            requireConfigured().setOverrideProductsByName(value)
        }

    /**
     * Consumes the Play Billing purchase identified by [purchaseToken] so the
     * product can be purchased again.
     *
     * @platform Android — iOS echoes the token back unchanged.
     * @param purchaseToken The Play Billing purchase token to consume.
     * @return The consumed purchase token.
     */
    public suspend fun consume(purchaseToken: String): String = requireConfigured().consume(purchaseToken)

    /**
     * Shows paywalls in light or dark mode regardless of the system setting.
     *
     * @param style The style to use; `null` or [InterfaceStyle.AUTOMATIC]
     * follows the system again.
     */
    public fun setInterfaceStyle(style: InterfaceStyle?) {
        requireConfigured().setInterfaceStyle(style)
    }

    /**
     * Fetches the Superwall configuration again without restarting the app,
     * e.g. after changing a campaign while testing. Returns immediately; the
     * fetch runs in the background.
     */
    public fun refreshConfiguration() {
        requireConfigured().refreshConfiguration()
    }

    // ---- Observer mode (Android) -------------------------------------------------

    /**
     * Reports that a purchase you make with your own Play Billing code is
     * about to start; Superwall tracks it as a transaction start. Follow it
     * with [observePurchaseResult] or [observePurchaseError].
     *
     * Needs `SuperwallOptions.shouldObservePurchases`. Android only: on iOS
     * SuperwallKit observes StoreKit by itself and this does nothing. Android
     * code that already holds Play Billing's own objects can pass those
     * instead, through the overloads in the Android source set.
     *
     * @param productId The identifier of the product being purchased. It is
     * skipped, with an error logged, if the store doesn't know it.
     */
    public fun observePurchaseStart(productId: String) {
        requireConfigured().observePurchaseStart(productId)
    }

    /**
     * Reports that the purchase reported with [observePurchaseStart] failed;
     * Superwall tracks it as a transaction failure. Android only; does
     * nothing on iOS.
     */
    public fun observePurchaseError(
        productId: String,
        error: String,
    ) {
        requireConfigured().observePurchaseError(productId, error)
    }

    /**
     * Reports the result of a purchase you made with your own Play Billing
     * code: pass on what your `PurchasesUpdatedListener` received. Superwall
     * tracks it as a completed transaction. Android only; does nothing on
     * iOS.
     *
     * @param billingResponseCode Play Billing's `BillingResult.responseCode` (0 is OK).
     * @param debugMessage Play Billing's `BillingResult.debugMessage`.
     * @param purchases The purchases, each as its original JSON and
     * signature. One whose JSON Play Billing can't read is left out.
     */
    public fun observePurchaseResult(
        billingResponseCode: Int,
        debugMessage: String = "",
        purchases: List<ObservedPurchase>,
    ) {
        requireConfigured().observePurchaseResult(billingResponseCode, debugMessage, purchases)
    }

    // ---- Notifications ----------------------------------------------------------

    /**
     * Cancels the local notifications Superwall scheduled, such as free trial
     * reminders.
     */
    public fun cancelAllScheduledNotifications() {
        requireConfigured().cancelAllScheduledNotifications()
    }

    /**
     * Reports the device's Firebase Cloud Messaging registration token, so
     * Superwall can send push notifications to it. Call it whenever the token
     * changes. The SDK has no Firebase dependency and doesn't ask for
     * notification permission itself.
     *
     * @platform Android — a no-op on iOS; use the `ByteArray` overload there.
     * @param token The FCM registration token.
     */
    public fun setPushToken(token: String) {
        requireConfigured().setPushToken(token)
    }

    /**
     * Reports the device's APNs token, so Superwall can send push
     * notifications to it. Call it from
     * `application(_:didRegisterForRemoteNotificationsWithDeviceToken:)`; it's
     * safe to call on every launch, as an unchanged token isn't sent again.
     * The SDK doesn't swizzle the app delegate, ask for notification
     * permission or register for remote notifications itself.
     *
     * @platform iOS — a no-op on Android; use the `String` overload there.
     * @param deviceToken The bytes of the APNs device token.
     */
    public fun setPushToken(deviceToken: ByteArray) {
        requireConfigured().setPushToken(deviceToken)
    }

    /**
     * Stops Superwall sending push notifications to this device. Remembered
     * across launches, [reset] and [identify] until [optInToNotifications]. It
     * doesn't change the system notification permission. On iOS, Superwall is
     * told even while [eventTrackingBehavior] is `NONE`, if the device's token
     * was sent to it before.
     */
    public fun optOutOfNotifications() {
        requireConfigured().setNotificationsEnabled(false)
    }

    /**
     * Lets Superwall send push notifications to this device again after
     * [optOutOfNotifications]. Devices are opted in by default.
     */
    public fun optInToNotifications() {
        requireConfigured().setNotificationsEnabled(true)
    }

    /**
     * Tells Superwall the user tapped a notification, so it can measure the
     * notifications it sends. Call it only for a tap, never when a message is
     * delivered. Notifications Superwall didn't send are ignored, so every
     * tapped notification's data can be passed in.
     *
     * @platform Android — a no-op on iOS, where the iOS-only
     * `Superwall.handleNotificationResponse` takes the `UNNotificationResponse`.
     * @param data The notification's FCM data.
     */
    public fun handleNotificationOpen(data: Map<String, String>) {
        requireConfigured().handleNotificationOpen(data)
    }

    // ---- Internals --------------------------------------------------------------

    /**
     * The pre-configure guard: returns the bridge, or throws
     * [SuperwallError.NotConfigured] when [configure] has not been called.
     * The guard-exemption list lives ONLY in the members that bypass this
     * (see the class KDoc).
     */
    /**
     * The configured bridge, for the platform source sets' public extensions
     * (the few members that take a platform object and so can't be declared
     * here). Same guard as every other member.
     */
    internal fun requireConfiguredBridge(): SuperwallBridge = requireConfigured()

    private fun requireConfigured(): SuperwallBridge {
        if (!configureCalled) throw SuperwallError.NotConfigured()
        return bridge
    }

    /**
     * Test seam for commonTest FakeBridge contract tests: swaps the bridge and
     * resets all facade state (configure gate, completions, delegate, streams).
     * Passing `null` restores the real platform bridge. Never called in
     * production code.
     */
    internal fun resetForTest(bridge: SuperwallBridge? = null) {
        bridgeOverride = bridge
        configureCalled = false
        configureResult = null
        inFlightConfigureCompletion = null
        pendingConfigureCompletions.clear()
        streams = StreamHolder()
        multiplexer = DelegateMultiplexer(streams)
    }
}
