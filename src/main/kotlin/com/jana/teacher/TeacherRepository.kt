package com.jana.teacher

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import java.util.Optional
import java.util.UUID

interface TeacherRepository : JpaRepository<TeacherProfile, UUID>,
                               JpaSpecificationExecutor<TeacherProfile> {
    fun findByUserId(userId: UUID): Optional<TeacherProfile>
    fun existsByUserId(userId: UUID): Boolean
    fun findAllByApprovalStatus(status: TeacherApprovalStatus, pageable: Pageable): Page<TeacherProfile>
}
