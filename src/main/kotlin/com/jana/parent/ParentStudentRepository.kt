package com.jana.parent

import org.springframework.data.jpa.repository.JpaRepository
import java.util.Optional
import java.util.UUID

interface ParentStudentRepository : JpaRepository<ParentStudent, UUID> {
    fun findAllByParentId(parentId: UUID): List<ParentStudent>
    fun findByParentIdAndStudentId(parentId: UUID, studentId: UUID): Optional<ParentStudent>
    fun existsByParentIdAndStudentId(parentId: UUID, studentId: UUID): Boolean
}
