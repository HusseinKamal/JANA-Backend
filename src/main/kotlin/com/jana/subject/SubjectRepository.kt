package com.jana.subject

import org.springframework.data.jpa.repository.JpaRepository
import java.util.UUID

interface SubjectRepository : JpaRepository<Subject, UUID> {
    fun findAllByStatus(status: SubjectStatus): List<Subject>
    fun findAllByStatusOrderByName(status: SubjectStatus): List<Subject>
    fun existsByNameIgnoreCase(name: String): Boolean
}
