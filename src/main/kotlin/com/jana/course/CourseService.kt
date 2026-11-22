package com.jana.course

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.web.multipart.MultipartFile
import java.util.UUID

interface CourseService {
    // ── Teacher course CRUD ───────────────────────────────────────────────────
    fun createCourse(teacherUserId: UUID, request: CreateCourseRequest): CourseSummaryDto
    fun listMyCourses(teacherUserId: UUID, pageable: Pageable): Page<CourseSummaryDto>
    fun getMyCourse(teacherUserId: UUID, courseId: UUID): CourseDetailDto
    fun updateCourse(teacherUserId: UUID, courseId: UUID, request: UpdateCourseRequest): CourseSummaryDto
    fun deleteCourse(teacherUserId: UUID, courseId: UUID)
    fun publishCourse(teacherUserId: UUID, courseId: UUID): CourseSummaryDto

    // ── Student / public course read ──────────────────────────────────────────
    fun listPublishedCourses(teacherProfileId: UUID, pageable: Pageable): Page<CourseSummaryDto>
    fun getPublishedCourse(teacherProfileId: UUID, courseId: UUID): CourseDetailDto

    // ── Teacher unit CRUD ─────────────────────────────────────────────────────
    fun createUnit(teacherUserId: UUID, courseId: UUID, request: CreateUnitRequest): UnitDto
    fun listUnits(teacherUserId: UUID, courseId: UUID): List<UnitDto>
    fun updateUnit(teacherUserId: UUID, courseId: UUID, unitId: UUID, request: UpdateUnitRequest): UnitDto
    fun deleteUnit(teacherUserId: UUID, courseId: UUID, unitId: UUID)

    // ── Teacher lesson CRUD ───────────────────────────────────────────────────
    fun createLesson(teacherUserId: UUID, unitId: UUID, request: CreateRecordedLessonRequest): RecordedLessonDto
    fun listLessons(teacherUserId: UUID, unitId: UUID): List<RecordedLessonDto>
    fun updateLesson(teacherUserId: UUID, unitId: UUID, lessonId: UUID, request: UpdateRecordedLessonRequest): RecordedLessonDto
    fun deleteLesson(teacherUserId: UUID, unitId: UUID, lessonId: UUID)

    // ── Student lesson read ───────────────────────────────────────────────────
    fun listLessonsForStudent(studentUserId: UUID, courseId: UUID, unitId: UUID): List<RecordedLessonDto>
    fun getLessonForStudent(studentUserId: UUID, courseId: UUID, unitId: UUID, lessonId: UUID): RecordedLessonDto

    // ── Video management ──────────────────────────────────────────────────────
    fun uploadVideo(teacherUserId: UUID, lessonId: UUID, file: MultipartFile): VideoDto
    fun deleteVideo(teacherUserId: UUID, lessonId: UUID)

    // ── File attachment management ────────────────────────────────────────────
    fun uploadFile(teacherUserId: UUID, lessonId: UUID, file: MultipartFile): LessonFileDto
    fun deleteFile(teacherUserId: UUID, lessonId: UUID, fileId: UUID)
    fun listFilesForStudent(studentUserId: UUID, lessonId: UUID): List<LessonFileDto>

    // ── Purchase ──────────────────────────────────────────────────────────────
    fun purchaseCourse(studentUserId: UUID, courseId: UUID): PurchaseReceiptDto
    fun listMyPurchases(studentUserId: UUID, pageable: Pageable): Page<PurchaseReceiptDto>
}
