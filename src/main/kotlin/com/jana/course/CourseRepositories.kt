package com.jana.course

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import java.util.Optional
import java.util.UUID

interface CourseRepository : JpaRepository<Course, UUID> {
    fun findAllByTeacherId(teacherId: UUID, pageable: Pageable): Page<Course>
    fun findAllByTeacherIdAndIsPublished(teacherId: UUID, isPublished: Boolean, pageable: Pageable): Page<Course>
}

interface CourseUnitRepository : JpaRepository<CourseUnit, UUID> {
    fun findAllByCourseIdOrderBySortOrder(courseId: UUID): List<CourseUnit>
}

interface RecordedLessonRepository : JpaRepository<RecordedLesson, UUID> {
    fun findAllByUnitIdOrderBySortOrder(unitId: UUID): List<RecordedLesson>
}

interface VideoRepository : JpaRepository<Video, UUID> {
    fun findByRecordedLessonId(recordedLessonId: UUID): Optional<Video>
}

interface LessonFileRepository : JpaRepository<LessonFile, UUID> {
    fun findAllByRecordedLessonId(recordedLessonId: UUID): List<LessonFile>
}

interface CoursePurchaseRepository : JpaRepository<CoursePurchase, UUID> {
    fun findByStudentIdAndCourseId(studentId: UUID, courseId: UUID): Optional<CoursePurchase>
    fun findAllByStudentId(studentId: UUID, pageable: Pageable): Page<CoursePurchase>
    fun existsByStudentIdAndCourseIdAndStatus(studentId: UUID, courseId: UUID, status: CoursePurchaseStatus): Boolean
}
