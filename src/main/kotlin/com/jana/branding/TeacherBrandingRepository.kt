package com.jana.branding

import org.springframework.data.jpa.repository.JpaRepository
import java.util.Optional
import java.util.UUID

interface TeacherBrandingRepository : JpaRepository<TeacherBranding, UUID> {
    fun findByTeacherId(teacherId: UUID): Optional<TeacherBranding>
}
