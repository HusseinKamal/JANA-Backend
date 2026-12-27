package com.jana.teacher

import com.jana.auth.User
import com.jana.common.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToOne
import jakarta.persistence.Table
import java.math.BigDecimal
import java.util.UUID

enum class TeacherApprovalStatus { PENDING, APPROVED, SUSPENDED }

@Entity
@Table(name = "teacher_profiles")
class TeacherProfile(
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    var user: User,

    // Read-only mirror of the user_id FK — lets services check ownership without loading the User entity.
    @Column(name = "user_id", insertable = false, updatable = false)
    val userId: UUID? = null,
    @Column(name = "teacher_code", nullable = false, unique = true, length = 8)
    var teacherCode: String,

    @Column(columnDefinition = "TEXT")
    var bio: String? = null,

    @Column(name = "profile_image")
    var profileImage: String? = null,

    @Column(columnDefinition = "TEXT")
    var qualifications: String? = null,

    @Column(name = "experience_years")
    var experienceYears: Int? = null,

    @Column(nullable = false)
    var timezone: String = "UTC",

    @Enumerated(EnumType.STRING)
    @Column(name = "approval_status", nullable = false)
    var approvalStatus: TeacherApprovalStatus = TeacherApprovalStatus.PENDING,

    @Column(name = "average_rating", precision = 3, scale = 2)
    var averageRating: BigDecimal? = null,

    @Column(name = "revenue_share_pct", nullable = false)
    var revenueSharePct: Int = 92
    // NO fullName field — lives on users.full_name per V1 comment
) : BaseEntity()
