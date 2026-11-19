package com.jana.notification

import com.jana.auth.User
import com.jana.common.BaseEntity
import com.jana.common.JsonbMapType
import jakarta.persistence.*
import org.hibernate.annotations.Type
import java.time.Instant

@Entity
@Table(name = "notifications")
class Notification(

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    var user: User,

    @Column(nullable = false, length = 50)
    var type: String,

    @Column(nullable = false, length = 255)
    var title: String,

    @Column(columnDefinition = "TEXT")
    var body: String? = null,

    @Column(name = "image_url", columnDefinition = "TEXT")
    var imageUrl: String? = null,

    @Column(name = "action_type", length = 50)
    var actionType: String? = null,

    @Column(name = "action_value", columnDefinition = "TEXT")
    var actionValue: String? = null,

    @Column(name = "is_read", nullable = false)
    var isRead: Boolean = false,

    @Column(name = "sent_at")
    var sentAt: Instant? = null,

    @Type(JsonbMapType::class)
    @Column(columnDefinition = "jsonb")
    var meta: Map<String, Any> = emptyMap()

) : BaseEntity()
