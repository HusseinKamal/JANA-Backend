package com.jana.payment

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Registers MockPaymentProvider as the default PaymentProvider.
 * To use a real gateway, declare a @Bean of type PaymentProvider elsewhere;
 * @ConditionalOnMissingBean will then suppress this default.
 */
@Configuration
class PaymentProviderConfig {

    @Bean
    @ConditionalOnMissingBean(PaymentProvider::class)
    fun mockPaymentProvider(): PaymentProvider = MockPaymentProvider()
}
