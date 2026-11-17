package com.jana.student

import org.springframework.data.jpa.repository.JpaRepository
import java.util.Optional
import java.util.UUID

interface StudentRepository : JpaRepository<StudentProfile, UUID> {
    fun findByUserId(userId: UUID): Optional<StudentProfile>
    fun existsByUserId(userId: UUID): Boolean
}
