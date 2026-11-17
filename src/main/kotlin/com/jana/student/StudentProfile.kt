package com.jana.student

import com.jana.auth.User
import com.jana.common.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToOne
import jakarta.persistence.Table

@Entity
@Table(name = "student_profiles")
class StudentProfile(
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    var user: User,

    @Column(name = "profile_image")
    var profileImage: String? = null,

    @Column(nullable = false)
    var timezone: String = "UTC",

    @Column(name = "preferred_language", nullable = false)
    var preferredLanguage: String = "en",

    @Column(columnDefinition = "TEXT")
    var bio: String? = null
    // NO fullName field — lives on users.full_name per V1 comment
) : BaseEntity()
