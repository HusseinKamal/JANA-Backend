package com.jana.review

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.UUID

interface ReviewRepository : JpaRepository<Review, UUID> {

    fun findAllByTeacherId(teacherProfileId: UUID, pageable: Pageable): Page<Review>

    fun existsByStudentIdAndLessonId(studentId: UUID, lessonId: UUID): Boolean

    fun findAllByLessonId(lessonId: UUID): List<Review>

    @Query("SELECT AVG(CAST(r.rating AS double)) FROM Review r WHERE r.teacher.id = :teacherProfileId")
    fun avgRatingByTeacher(@Param("teacherProfileId") teacherProfileId: UUID): Double?

    @Query("SELECT COUNT(r) FROM Review r WHERE r.teacher.id = :teacherProfileId")
    fun countByTeacherProfileId(@Param("teacherProfileId") teacherProfileId: UUID): Long
}
