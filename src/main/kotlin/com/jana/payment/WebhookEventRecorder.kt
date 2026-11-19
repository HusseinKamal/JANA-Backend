package com.jana.payment

import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional

/**
 * Isolates webhook event insertion into its own REQUIRES_NEW transaction so that
 * the unique-constraint violation on (provider, event_id) is caught here — before
 * the outer handleWebhook transaction has a chance to commit — rather than
 * propagating as an UnexpectedRollbackException at the transaction boundary.
 *
 * saveAndFlush() forces the INSERT immediately within the inner transaction so
 * the DataIntegrityViolationException is thrown and caught here, not deferred to
 * commit time.
 */
@Service
class WebhookEventRecorder(
    private val webhookEventRepository: WebhookEventRepository
) {
    private val log = LoggerFactory.getLogger(WebhookEventRecorder::class.java)

    /**
     * Attempts to record a new webhook event in its own transaction.
     * Returns the saved [WebhookEvent] on success, or null if a duplicate
     * (provider, eventId) already exists (race-condition idempotency).
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun record(provider: String, eventId: String, eventType: String): WebhookEvent? {
        return try {
            webhookEventRepository.saveAndFlush(
                WebhookEvent(
                    provider  = provider,
                    eventId   = eventId,
                    eventType = eventType,
                    processed = false
                )
            )
        } catch (e: DataIntegrityViolationException) {
            log.info("Race condition: duplicate webhook event: provider=$provider eventId=$eventId")
            null
        }
    }
}
