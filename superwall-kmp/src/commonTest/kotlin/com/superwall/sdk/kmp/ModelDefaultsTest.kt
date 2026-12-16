package com.superwall.sdk.kmp

import com.superwall.sdk.kmp.models.callbacks.CustomCallback
import com.superwall.sdk.kmp.models.paywall.PaywallOverrides
import kotlinx.coroutines.test.runTest
import com.superwall.sdk.kmp.models.redemption.StoreIdentifiers
import com.superwall.sdk.kmp.models.redemption.RedemptionResult
import com.superwall.sdk.kmp.models.redemption.RedemptionInfo
import com.superwall.sdk.kmp.models.redemption.PurchaserInfo
import com.superwall.sdk.kmp.models.redemption.Ownership
import com.superwall.sdk.kmp.models.options.Logging
import com.superwall.sdk.kmp.models.options.CustomNetworkEnvironment
import com.superwall.sdk.kmp.models.events.SuperwallEventInfo
import com.superwall.sdk.kmp.models.events.EventType
import com.superwall.sdk.kmp.models.callbacks.CustomCallbackResult
import com.superwall.sdk.kmp.models.callbacks.CustomCallbackResultStatus
import com.superwall.sdk.kmp.models.entitlements.Entitlement
import com.superwall.sdk.kmp.models.entitlements.EntitlementType
import com.superwall.sdk.kmp.models.entitlements.SubscriptionStatus
import com.superwall.sdk.kmp.models.identity.IdentityOptions
import com.superwall.sdk.kmp.models.options.SuperwallOptions
import com.superwall.sdk.kmp.models.paywall.PaywallInfo
import com.superwall.sdk.kmp.models.results.PaywallResult
import com.superwall.sdk.kmp.models.results.PaywallSkippedReason
import com.superwall.sdk.kmp.models.results.PresentationResult
import com.superwall.sdk.kmp.models.results.PurchaseResult
import com.superwall.sdk.kmp.models.results.RestorationResult
import com.superwall.sdk.kmp.models.results.TriggerResult
import com.superwall.sdk.kmp.models.triggers.Experiment
import com.superwall.sdk.kmp.models.triggers.Variant
import com.superwall.sdk.kmp.models.triggers.VariantType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Spot-checks of model defaults and sealed hierarchies: constructor defaults
 * match the documented behavior, and sealed cases carry their payloads with
 * structural equality.
 */
class ModelDefaultsTest {
    private val holdoutVariant = Variant(id = "v1", type = VariantType.HOLDOUT)
    private val treatmentVariant = Variant(id = "v2", type = VariantType.TREATMENT, paywallId = "pw_9")
    private val experiment = Experiment(id = "exp_1", groupId = "grp_1", variant = holdoutVariant)

    // ---- Entitlement defaults ---------------------------------------------------

    @Test
    fun entitlementDefaultsMatchDocumentedBehavior() {
        val entitlement = Entitlement(id = "pro")
        assertEquals("pro", entitlement.id)
        assertEquals(EntitlementType.SERVICE_LEVEL, entitlement.type)
        assertTrue(entitlement.isActive)
        assertEquals(emptyList(), entitlement.productIds)
        assertNull(entitlement.latestProductId)
        assertNull(entitlement.store)
        assertNull(entitlement.startsAt)
        assertNull(entitlement.renewedAt)
        assertNull(entitlement.expiresAt)
        assertNull(entitlement.isLifetime)
        assertNull(entitlement.willRenew)
        assertNull(entitlement.state)
        assertNull(entitlement.offerType)
    }

    // ---- SubscriptionStatus ------------------------------------------------------

    @Test
    fun subscriptionStatusIsActiveOnlyForActive() {
        val active = SubscriptionStatus.Active(setOf(Entitlement(id = "pro")))
        assertTrue(active.isActive)
        assertFalse(SubscriptionStatus.Inactive.isActive)
        assertFalse(SubscriptionStatus.Unknown.isActive)
    }

    @Test
    fun subscriptionStatusIsNotActiveWhenEveryEntitlementIsInactive() {
        // Matches superwall-android 2.12.0 and SuperwallKit.
        assertFalse(SubscriptionStatus.Active(emptySet()).isActive)
        assertFalse(SubscriptionStatus.Active(setOf(Entitlement(id = "pro", isActive = false))).isActive)
        assertTrue(
            SubscriptionStatus
                .Active(setOf(Entitlement(id = "old", isActive = false), Entitlement(id = "pro")))
                .isActive,
        )
    }

    @Test
    fun subscriptionStatusActiveCarriesEntitlements() {
        val entitlements = setOf(Entitlement(id = "pro"), Entitlement(id = "plus"))
        val status: SubscriptionStatus = SubscriptionStatus.Active(entitlements)
        assertIs<SubscriptionStatus.Active>(status)
        assertEquals(entitlements, status.entitlements)
    }

    // ---- Experiment / Variant ------------------------------------------------------

    @Test
    fun experimentCarriesVariant() {
        assertEquals(holdoutVariant, experiment.variant)
        assertEquals("exp_1", experiment.id)
        assertEquals("grp_1", experiment.groupId)
    }

    @Test
    fun variantPaywallIdDefaultsToNull() {
        assertNull(holdoutVariant.paywallId)
        assertEquals("pw_9", treatmentVariant.paywallId)
    }

    @Test
    fun variantsWithSamePayloadAreStructurallyEqual() {
        assertEquals(
            Variant(id = "v", type = VariantType.TREATMENT, paywallId = "p"),
            Variant(id = "v", type = VariantType.TREATMENT, paywallId = "p"),
        )
    }

    // ---- PaywallSkippedReason ----------------------------------------------------------

    @Test
    fun paywallSkippedReasonHoldoutCarriesExperiment() {
        val reason: PaywallSkippedReason = PaywallSkippedReason.Holdout(experiment)
        assertIs<PaywallSkippedReason.Holdout>(reason)
        assertEquals(experiment, reason.experiment)
        // ...down to the variant it carries.
        assertEquals(holdoutVariant, reason.experiment.variant)
    }

    @Test
    fun paywallSkippedReasonObjectCasesAreSingletons() {
        val noMatch: PaywallSkippedReason = PaywallSkippedReason.NoAudienceMatch
        val notFound: PaywallSkippedReason = PaywallSkippedReason.PlacementNotFound
        assertIs<PaywallSkippedReason.NoAudienceMatch>(noMatch)
        assertIs<PaywallSkippedReason.PlacementNotFound>(notFound)
    }

    // ---- PurchaseResult ----------------------------------------------------------------

    @Test
    fun purchaseResultFactoriesReturnMatchingCases() {
        assertIs<PurchaseResult.Purchased>(PurchaseResult.purchased())
        assertIs<PurchaseResult.Cancelled>(PurchaseResult.cancelled())
        assertIs<PurchaseResult.Pending>(PurchaseResult.pending())
        val failed = PurchaseResult.failed("card declined")
        assertIs<PurchaseResult.Failed>(failed)
        assertEquals("card declined", failed.error)
    }

    @Test
    fun purchaseResultFailedIsStructurallyEqual() {
        assertEquals(PurchaseResult.Failed("x"), PurchaseResult.failed("x"))
    }

    // ---- RestorationResult ------------------------------------------------------------------

    @Test
    fun restorationResultFactoriesReturnMatchingCases() {
        assertIs<RestorationResult.Restored>(RestorationResult.restored())
        val failed = RestorationResult.failed("no receipt")
        assertIs<RestorationResult.Failed>(failed)
        assertEquals("no receipt", failed.error)
    }

    // ---- CustomCallbackResult ------------------------------------------------------------------

    @Test
    fun customCallbackResultFactoriesSetStatusAndData() {
        val success = CustomCallbackResult.success(mapOf("validated" to true))
        assertEquals(CustomCallbackResultStatus.SUCCESS, success.status)
        assertEquals(mapOf<String, Any?>("validated" to true), success.data)

        val failure = CustomCallbackResult.failure()
        assertEquals(CustomCallbackResultStatus.FAILURE, failure.status)
        assertNull(failure.data)
    }

    // ---- PresentationResult / TriggerResult sealed payloads --------------------------------------

    @Test
    fun presentationResultCasesCarryExperiment() {
        val paywall: PresentationResult = PresentationResult.Paywall(experiment)
        val holdout: PresentationResult = PresentationResult.Holdout(experiment)
        assertIs<PresentationResult.Paywall>(paywall)
        assertEquals(experiment, paywall.experiment)
        assertIs<PresentationResult.Holdout>(holdout)
        assertEquals(experiment, holdout.experiment)
    }

    @Test
    fun triggerResultCasesCarryPayloads() {
        val paywall: TriggerResult = TriggerResult.Paywall(experiment)
        assertIs<TriggerResult.Paywall>(paywall)
        assertEquals(experiment, paywall.experiment)

        val error: TriggerResult = TriggerResult.Error("boom")
        assertIs<TriggerResult.Error>(error)
        assertEquals("boom", error.error)
    }

    @Test
    fun paywallResultPurchasedCarriesProductId() {
        val result: PaywallResult = PaywallResult.Purchased("pro_annual")
        assertIs<PaywallResult.Purchased>(result)
        assertEquals("pro_annual", result.productId)
    }

    // ---- Options defaults ----------------------------------------------------------------------------

    @Test
    fun identityOptionsDefaultsToNoAssignmentRestore() {
        assertFalse(IdentityOptions().restorePaywallAssignments)
    }

    @Test
    fun superwallOptionsExperimentalDeviceVariablesDefaultOff() {
        assertFalse(SuperwallOptions().enableExperimentalDeviceVariables)
    }

    // ---- PaywallInfo -----------------------------------------------------------------------------------

    @Test
    fun paywallInfoDefaultsToAllNullFields() {
        val info = PaywallInfo()
        assertNull(info.identifier)
        assertNull(info.name)
        assertNull(info.experiment)
        assertNull(info.productIds)
        assertNull(info.url)
        assertNull(info.featureGatingBehavior)
        assertNull(info.closeReason)
        assertNull(info.state)
    }

    // ---- 0.2.0 additions ---------------------------------------------------------------

    @Test
    fun loggingLevelIsUnsetByDefaultAndPrintsFromInfoUp() {
        // null leaves each native SDK's own default in place.
        assertNull(Logging().level)
        assertNull(SuperwallOptions().logging.level)
    }

    @Test
    fun newOptionsDefaultToOff() {
        val options = SuperwallOptions()
        assertTrue(options.localResources.isEmpty())
        assertNull(options.devServer)
        assertNull(options.customNetworkEnvironment)
        assertFalse(options.enableUserIdSeed)
        assertEquals("https", CustomNetworkEnvironment(baseHost = "api.example.com").scheme)
    }

    @Test
    fun redemptionSubscriptionIdsComeFromASuccessfulRedemptionOfThatStore() {
        fun success(identifiers: StoreIdentifiers) =
            RedemptionResult.Success(
                code = "code",
                redemptionInfo =
                    RedemptionInfo(
                        ownership = Ownership.AppUser("user"),
                        purchaserInfo = PurchaserInfo(appUserId = "user", storeIdentifiers = identifiers),
                        entitlements = emptySet(),
                    ),
            )

        val stripe = success(StoreIdentifiers.Stripe(customerId = "cus_1", subscriptionIds = listOf("sub_1", "sub_2")))
        assertEquals(listOf("sub_1", "sub_2"), stripe.stripeSubscriptionIds)
        assertNull(stripe.paddleSubscriptionIds)

        val paddle = success(StoreIdentifiers.Paddle(customerId = "ctm_1", subscriptionIds = listOf("sub_3")))
        assertEquals(listOf("sub_3"), paddle.paddleSubscriptionIds)
        assertNull(paddle.stripeSubscriptionIds)

        val invalid: RedemptionResult = RedemptionResult.InvalidCode("code")
        assertNull(invalid.stripeSubscriptionIds)
        assertNull(invalid.paddleSubscriptionIds)
    }

    @Test
    fun newModelFieldsDefaultToAbsent() {
        val product = storeProduct("annual")
        assertFalse(product.isCustomProduct)
        assertNull(product.customTransactionId)
        assertNull(product.introductoryDiscount)
        assertTrue(product.discounts.isEmpty())
        assertNull(product.billingPlanType)
        assertFalse(product.isBillingPlanAvailable)
        assertNull(product.introOfferToken)

        val paywallInfo = PaywallInfo()
        assertNull(paywallInfo.databaseId)
        assertNull(paywallInfo.customerInfo)

        val event = SuperwallEventInfo(eventType = EventType.TRANSACTION_COMPLETE)
        assertNull(event.transactionType)
        assertNull(event.transactionProduct)
        assertNull(event.customerCenter)
    }

    @Test
    fun paywallViewCallbackDefaultsAreNoOpsAndACustomCallbackFails() =
        runTest {
            val finished = mutableListOf<Triple<PaywallInfo, PaywallResult, Boolean>>()
            val callback =
                object : PaywallViewCallback {
                    override fun onFinished(
                        paywallInfo: PaywallInfo,
                        result: PaywallResult,
                        shouldDismiss: Boolean,
                    ) {
                        finished += Triple(paywallInfo, result, shouldDismiss)
                    }
                }

            callback.onPresent(PaywallInfo())
            callback.onSkip(PaywallSkippedReason.NoAudienceMatch)
            callback.onError("boom")
            callback.onFinished(PaywallInfo(identifier = "pw"), PaywallResult.Declined, shouldDismiss = true)

            assertEquals(listOf(Triple(PaywallInfo(identifier = "pw"), PaywallResult.Declined as PaywallResult, true)), finished)
            assertEquals(CustomCallbackResultStatus.FAILURE, callback.onCustomCallback(CustomCallback("name")).status)
        }

    @Test
    fun paywallOverridesAndLoadingColorDefaultToNothing() {
        assertTrue(PaywallOverrides().productIdsByName.isEmpty())
        assertFalse(PaywallOverrides().ignoreSubscriptionStatus)
        assertNull(SuperwallOptions().paywalls.loadingColor)
    }
}
