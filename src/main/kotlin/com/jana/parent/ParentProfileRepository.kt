package com.jana.parent

import org.springframework.data.jpa.repository.JpaRepository
import java.util.Optional
import java.util.UUID

interface ParentProfileRepository : JpaRepository<ParentProfile, UUID> {
    fun findByUserId(userId: UUID): Optional<ParentProfile>
    fun existsByUserId(userId: UUID): Boolean
}
