package com.jana.branding

import com.jana.common.JsonbMapType
import com.jana.teacher.TeacherProfile
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToOne
import jakarta.persistence.Table
import org.hibernate.annotations.CreationTimestamp
import org.hibernate.annotations.Type
import org.hibernate.annotations.UpdateTimestamp
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "teacher_branding")
class TeacherBranding(
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "teacher_id", nullable = false, unique = true)
    var teacher: TeacherProfile,

    @Column(name = "teacher_id", insertable = false, updatable = false)
    val teacherId: UUID? = null,

    @Column(name = "display_name")
    var displayName: String? = null,

    @Column
    var tagline: String? = null,

    @Column(name = "logo_url")
    var logoUrl: String? = null,

    @Column(name = "banner_url")
    var bannerUrl: String? = null,

    @Column(name = "primary_color")
    var primaryColor: String? = null,

    @Column(name = "secondary_color")
    var secondaryColor: String? = null,

    @Column(name = "about_html", columnDefinition = "TEXT")
    var aboutHtml: String? = null,

    @Type(JsonbMapType::class)
    @Column(name = "social_links", columnDefinition = "jsonb")
    var socialLinks: Map<String, Any>? = null,

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,

    @CreationTimestamp
    @Column(name = "created_at", updatable = false, nullable = false)
    var createdAt: Instant? = null,

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant? = null
)
