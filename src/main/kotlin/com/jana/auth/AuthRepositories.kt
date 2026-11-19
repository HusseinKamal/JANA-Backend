package com.jana.auth

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.Optional
import java.util.UUID

interface UserRepository : JpaRepository<User, UUID> {
    fun findByEmail(email: String): Optional<User>
    fun existsByEmail(email: String): Boolean
    fun findByProviderAndProviderId(provider: AuthProvider, providerId: String): Optional<User>
    fun findAllByStatus(status: UserStatus): List<User>
    fun findAllByRoleAndStatus(role: UserRole, status: UserStatus): List<User>
}

interface RefreshTokenRepository : JpaRepository<RefreshToken, UUID> {
    fun findByTokenHash(tokenHash: String): Optional<RefreshToken>

    @Modifying
    @Query("DELETE FROM RefreshToken r WHERE r.user.id = :userId")
    fun deleteAllByUserId(@Param("userId") userId: UUID)
}

interface PasswordResetTokenRepository : JpaRepository<PasswordResetToken, UUID> {
    fun findTopByUserIdOrderByCreatedAtDesc(userId: UUID): Optional<PasswordResetToken>

    @Modifying
    @Query("DELETE FROM PasswordResetToken t WHERE t.user.id = :userId")
    fun deleteAllByUserId(@Param("userId") userId: UUID)
}

interface EmailVerificationTokenRepository : JpaRepository<EmailVerificationToken, UUID> {
    fun findTopByUserIdOrderByCreatedAtDesc(userId: UUID): Optional<EmailVerificationToken>

    @Modifying
    @Query("DELETE FROM EmailVerificationToken t WHERE t.user.id = :userId")
    fun deleteAllByUserId(@Param("userId") userId: UUID)
}
