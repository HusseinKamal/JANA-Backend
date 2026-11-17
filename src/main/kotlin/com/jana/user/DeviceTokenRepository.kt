package com.jana.user

import org.springframework.data.jpa.repository.JpaRepository
import java.util.Optional
import java.util.UUID

interface DeviceTokenRepository : JpaRepository<DeviceToken, UUID> {
    fun findByToken(token: String): Optional<DeviceToken>
    fun findAllByUserIdAndIsActiveTrue(userId: UUID): List<DeviceToken>
}
