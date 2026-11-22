package com.jana.payment

import jakarta.persistence.*
import org.hibernate.annotations.CreationTimestamp
import java.time.Instant
import java.util.UUID

@Entity
@Table(
    name = "webhook_events",
    uniqueConstraints = [UniqueConstraint(columnNames = ["provider", "event_id"])]
)
class WebhookEvent(

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,

    @Column(nullable = false, length = 50)
    var provider: String,

    @Column(name = "event_id", nullable = false, length = 255)
    var eventId: String,

    @Column(name = "event_type", nullable = false, length = 100)
    var eventType: String,

    @Column(nullable = false)
    var processed: Boolean = false,

    @Column(name = "processed_at")
    var processedAt: Instant? = null,

    @CreationTimestamp
    @Column(name = "created_at", updatable = false, nullable = false)
    var createdAt: Instant? = null
)
