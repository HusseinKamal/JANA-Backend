package com.jana.upload

import org.springframework.data.jpa.repository.JpaRepository
import java.util.UUID

interface LessonMaterialRepository : JpaRepository<LessonMaterial, UUID> {
    fun findAllByLessonIdOrderByCreatedAtDesc(lessonId: UUID): List<LessonMaterial>
    fun countByLessonId(lessonId: UUID): Long
}
