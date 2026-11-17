package com.jana.auth

import com.jana.common.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "password_reset_tokens")
class PasswordResetToken(
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    var user: User,

    @Column(name = "otp_hash", nullable = false)
    var otpHash: String,

    @Column(name = "expires_at", nullable = false)
    var expiresAt: Instant,

    var used: Boolean = false
) : BaseEntity()

@Entity
@Table(name = "email_verification_tokens")
class EmailVerificationToken(
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    var user: User,

    @Column(name = "otp_hash", nullable = false)
    var otpHash: String,

    @Column(name = "expires_at", nullable = false)
    var expiresAt: Instant,

    var used: Boolean = false
) : BaseEntity()
