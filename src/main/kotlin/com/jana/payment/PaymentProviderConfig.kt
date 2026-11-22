package com.jana.payment

/**
 * PaymentProvider registration is now handled by [MockPaymentProvider],
 * [FawryPaymentProvider], and [PaymobPaymentProvider] @Component beans.
 * [PaymentGatewayService] acts as the primary delegating provider that
 * loads the active gateway from the payment_gateways table.
 *
 * This file is intentionally left empty — the old @ConditionalOnMissingBean
 * pattern is replaced by the @Component-based discovery approach.
 */
