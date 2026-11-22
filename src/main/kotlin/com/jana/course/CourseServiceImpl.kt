package com.jana.course

import com.jana.common.BadRequestException
import com.jana.common.ConflictException
import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import com.jana.enrollment.TeacherStudentRepository
import com.jana.enrollment.TeacherStudentStatus
import com.jana.storage.StorageService
import com.jana.student.StudentRepository
import com.jana.teacher.TeacherRepository
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.multipart.MultipartFile
import java.time.Instant
import java.util.UUID

@Service
class CourseServiceImpl(
    private val courseRepository: CourseRepository,
    private val unitRepository: CourseUnitRepository,
    private val lessonRepository: RecordedLessonRepository,
    private val videoRepository: VideoRepository,
    private val lessonFileRepository: LessonFileRepository,
    private val purchaseRepository: CoursePurchaseRepository,
    private val teacherRepository: TeacherRepository,
    private val studentRepository: StudentRepository,
    private val enrollmentRepository: TeacherStudentRepository,
    private val storageService: StorageService
) : CourseService {

    // ── Course CRUD ───────────────────────────────────────────────────────────

    @Transactional
    override fun createCourse(teacherUserId: UUID, request: CreateCourseRequest): CourseSummaryDto {
        val teacher = teacherRepository.findByUserId(teacherUserId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        val course = courseRepository.save(
            Course(
                teacher      = teacher,
                title        = request.title,
                description  = request.description,
                thumbnailUrl = request.thumbnailUrl,
                price        = request.price,
                currency     = request.currency,
                level        = request.level
            )
        )
        return course.toSummaryDto()
    }

    override fun listMyCourses(teacherUserId: UUID, pageable: Pageable): Page<CourseSummaryDto> {
        val teacher = teacherRepository.findByUserId(teacherUserId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        return courseRepository.findAllByTeacherId(teacher.id!!, pageable).map { it.toSummaryDto() }
    }

    override fun getMyCourse(teacherUserId: UUID, courseId: UUID): CourseDetailDto {
        val course = findTeacherCourse(teacherUserId, courseId)
        return toDetailDto(course)
    }

    @Transactional
    override fun updateCourse(teacherUserId: UUID, courseId: UUID, request: UpdateCourseRequest): CourseSummaryDto {
        val course = findTeacherCourse(teacherUserId, courseId)
        request.title?.let        { course.title        = it }
        request.description?.let  { course.description  = it }
        request.thumbnailUrl?.let { course.thumbnailUrl = it }
        request.price?.let        { course.price        = it }
        request.currency?.let     { course.currency     = it }
        request.level?.let        { course.level        = it }
        return courseRepository.save(course).toSummaryDto()
    }

    @Transactional
    override fun deleteCourse(teacherUserId: UUID, courseId: UUID) {
        val course = findTeacherCourse(teacherUserId, courseId)
        courseRepository.delete(course)
    }

    @Transactional
    override fun publishCourse(teacherUserId: UUID, courseId: UUID): CourseSummaryDto {
        val course = findTeacherCourse(teacherUserId, courseId)
        course.isPublished = true
        return courseRepository.save(course).toSummaryDto()
    }

    override fun listPublishedCourses(teacherProfileId: UUID, pageable: Pageable): Page<CourseSummaryDto> {
        teacherRepository.findById(teacherProfileId)
            .orElseThrow { NotFoundException("Teacher not found") }
        return courseRepository.findAllByTeacherIdAndIsPublished(teacherProfileId, true, pageable)
            .map { it.toSummaryDto() }
    }

    override fun getPublishedCourse(teacherProfileId: UUID, courseId: UUID): CourseDetailDto {
        val course = courseRepository.findById(courseId)
            .orElseThrow { NotFoundException("Course not found") }
        if (course.teacherId != teacherProfileId || !course.isPublished) {
            throw NotFoundException("Course not found")
        }
        return toDetailDto(course)
    }

    // ── Unit CRUD ─────────────────────────────────────────────────────────────

    @Transactional
    override fun createUnit(teacherUserId: UUID, courseId: UUID, request: CreateUnitRequest): UnitDto {
        val course = findTeacherCourse(teacherUserId, courseId)
        val unit = unitRepository.save(
            CourseUnit(
                course      = course,
                title       = request.title,
                description = request.description,
                sortOrder   = request.sortOrder
            )
        )
        return unit.toDto()
    }

    override fun listUnits(teacherUserId: UUID, courseId: UUID): List<UnitDto> {
        findTeacherCourse(teacherUserId, courseId)
        return unitRepository.findAllByCourseIdOrderBySortOrder(courseId)
            .map { unit ->
                val lessons = lessonRepository.findAllByUnitIdOrderBySortOrder(unit.id!!)
                    .map { lesson ->
                        val hasVideo = videoRepository.findByRecordedLessonId(lesson.id!!).isPresent
                        lesson.toDto(hasVideo)
                    }
                unit.toDto(lessons)
            }
    }

    @Transactional
    override fun updateUnit(teacherUserId: UUID, courseId: UUID, unitId: UUID, request: UpdateUnitRequest): UnitDto {
        findTeacherCourse(teacherUserId, courseId)
        val unit = findUnit(unitId, courseId)
        request.title?.let       { unit.title       = it }
        request.description?.let { unit.description = it }
        request.sortOrder?.let   { unit.sortOrder   = it }
        return unitRepository.save(unit).toDto()
    }

    @Transactional
    override fun deleteUnit(teacherUserId: UUID, courseId: UUID, unitId: UUID) {
        findTeacherCourse(teacherUserId, courseId)
        val unit = findUnit(unitId, courseId)
        unitRepository.delete(unit)
    }

    // ── Lesson CRUD ───────────────────────────────────────────────────────────

    @Transactional
    override fun createLesson(teacherUserId: UUID, unitId: UUID, request: CreateRecordedLessonRequest): RecordedLessonDto {
        val unit = findTeacherUnit(teacherUserId, unitId)
        val lesson = lessonRepository.save(
            RecordedLesson(
                unit          = unit,
                title         = request.title,
                description   = request.description,
                sortOrder     = request.sortOrder,
                isFreePreview = request.isFreePreview
            )
        )
        return lesson.toDto()
    }

    override fun listLessons(teacherUserId: UUID, unitId: UUID): List<RecordedLessonDto> {
        findTeacherUnit(teacherUserId, unitId)
        return lessonRepository.findAllByUnitIdOrderBySortOrder(unitId)
            .map { lesson ->
                val hasVideo = videoRepository.findByRecordedLessonId(lesson.id!!).isPresent
                lesson.toDto(hasVideo)
            }
    }

    @Transactional
    override fun updateLesson(
        teacherUserId: UUID, unitId: UUID, lessonId: UUID, request: UpdateRecordedLessonRequest
    ): RecordedLessonDto {
        findTeacherUnit(teacherUserId, unitId)
        val lesson = findLesson(lessonId, unitId)
        request.title?.let         { lesson.title         = it }
        request.description?.let   { lesson.description   = it }
        request.sortOrder?.let     { lesson.sortOrder     = it }
        request.isFreePreview?.let { lesson.isFreePreview = it }
        return lessonRepository.save(lesson).toDto()
    }

    @Transactional
    override fun deleteLesson(teacherUserId: UUID, unitId: UUID, lessonId: UUID) {
        findTeacherUnit(teacherUserId, unitId)
        val lesson = findLesson(lessonId, unitId)
        // Delete associated video from storage
        videoRepository.findByRecordedLessonId(lesson.id!!).ifPresent { video ->
            storageService.delete(video.storageKey)
        }
        lessonRepository.delete(lesson)
    }

    // ── Student lesson read ───────────────────────────────────────────────────

    override fun listLessonsForStudent(studentUserId: UUID, courseId: UUID, unitId: UUID): List<RecordedLessonDto> {
        val (student, course) = resolveStudentCourseAccess(studentUserId, courseId)
        val unit = unitRepository.findById(unitId)
            .orElseThrow { NotFoundException("Unit not found") }
        if (unit.courseId != courseId) throw NotFoundException("Unit not found")
        return lessonRepository.findAllByUnitIdOrderBySortOrder(unitId)
            .map { lesson ->
                val hasVideo = videoRepository.findByRecordedLessonId(lesson.id!!).isPresent
                lesson.toDto(hasVideo)
            }
    }

    override fun getLessonForStudent(studentUserId: UUID, courseId: UUID, unitId: UUID, lessonId: UUID): RecordedLessonDto {
        resolveStudentCourseAccess(studentUserId, courseId)
        val unit = unitRepository.findById(unitId).orElseThrow { NotFoundException("Unit not found") }
        if (unit.courseId != courseId) throw NotFoundException("Unit not found")
        val lesson = findLesson(lessonId, unitId)
        val hasVideo = videoRepository.findByRecordedLessonId(lesson.id!!).isPresent
        return lesson.toDto(hasVideo)
    }

    // ── Video management ──────────────────────────────────────────────────────

    @Transactional
    override fun uploadVideo(teacherUserId: UUID, lessonId: UUID, file: MultipartFile): VideoDto {
        val lesson = findTeacherLesson(teacherUserId, lessonId)

        if (file.isEmpty) throw BadRequestException("File is empty")
        val contentType = file.contentType ?: "application/octet-stream"

        val key = "videos/${lesson.id}/${UUID.randomUUID()}.${extensionOf(file)}"
        storageService.store(key, file.bytes, contentType)

        // Remove existing video if present
        videoRepository.findByRecordedLessonId(lesson.id!!).ifPresent { existing ->
            storageService.delete(existing.storageKey)
            videoRepository.delete(existing)
        }

        val video = videoRepository.save(
            Video(
                recordedLesson   = lesson,
                storageKey       = key,
                originalFilename = file.originalFilename,
                contentType      = contentType,
                sizeBytes        = file.size,
                status           = VideoStatus.READY  // synchronous for now
            )
        )
        return video.toDto()
    }

    @Transactional
    override fun deleteVideo(teacherUserId: UUID, lessonId: UUID) {
        val lesson = findTeacherLesson(teacherUserId, lessonId)
        val video = videoRepository.findByRecordedLessonId(lesson.id!!)
            .orElseThrow { NotFoundException("No video for this lesson") }
        storageService.delete(video.storageKey)
        videoRepository.delete(video)
    }

    // ── File attachment management ────────────────────────────────────────────

    @Transactional
    override fun uploadFile(teacherUserId: UUID, lessonId: UUID, file: MultipartFile): LessonFileDto {
        val lesson = findTeacherLesson(teacherUserId, lessonId)
        if (file.isEmpty) throw BadRequestException("File is empty")
        val contentType = file.contentType ?: "application/octet-stream"
        val key = "files/${lesson.id}/${UUID.randomUUID()}.${extensionOf(file)}"
        val url = storageService.store(key, file.bytes, contentType)
        val lessonFile = lessonFileRepository.save(
            LessonFile(
                recordedLesson   = lesson,
                storageKey       = key,
                originalFilename = file.originalFilename ?: key,
                contentType      = contentType,
                sizeBytes        = file.size
            )
        )
        return lessonFile.toDto(url)
    }

    @Transactional
    override fun deleteFile(teacherUserId: UUID, lessonId: UUID, fileId: UUID) {
        val lesson = findTeacherLesson(teacherUserId, lessonId)
        val lessonFile = lessonFileRepository.findById(fileId)
            .orElseThrow { NotFoundException("File not found") }
        if (lessonFile.recordedLessonId != lesson.id) throw NotFoundException("File not found")
        storageService.delete(lessonFile.storageKey)
        lessonFileRepository.delete(lessonFile)
    }

    override fun listFilesForStudent(studentUserId: UUID, lessonId: UUID): List<LessonFileDto> {
        val lesson = lessonRepository.findById(lessonId).orElseThrow { NotFoundException("Lesson not found") }
        val unit = unitRepository.findById(lesson.unitId!!).orElseThrow { NotFoundException("Unit not found") }
        // Check access: free preview or purchased
        if (!lesson.isFreePreview) {
            val student = studentRepository.findByUserId(studentUserId)
                .orElseThrow { NotFoundException("Student profile not found") }
            val course = courseRepository.findById(unit.courseId!!).orElseThrow { NotFoundException("Course not found") }
            if (!purchaseRepository.existsByStudentIdAndCourseIdAndStatus(
                    student.id!!, course.id!!, CoursePurchaseStatus.COMPLETED)) {
                throw ForbiddenException("Purchase the course to access lesson files")
            }
        }
        return lessonFileRepository.findAllByRecordedLessonId(lessonId)
            .map { it.toDto(storageService.generatePresignedUrl(it.storageKey, 3600)) }
    }

    // ── Purchase ──────────────────────────────────────────────────────────────

    @Transactional
    override fun purchaseCourse(studentUserId: UUID, courseId: UUID): PurchaseReceiptDto {
        val student = studentRepository.findByUserId(studentUserId)
            .orElseThrow { NotFoundException("Student profile not found") }
        val course = courseRepository.findById(courseId)
            .orElseThrow { NotFoundException("Course not found") }
        if (!course.isPublished) throw NotFoundException("Course not found")

        val existing = purchaseRepository.findByStudentIdAndCourseId(student.id!!, course.id!!)
        if (existing.isPresent && existing.get().status == CoursePurchaseStatus.COMPLETED) {
            throw ConflictException("Course already purchased")
        }

        val purchase = purchaseRepository.save(
            CoursePurchase(
                student     = student,
                course      = course,
                amount      = course.price,
                currency    = course.currency,
                status      = CoursePurchaseStatus.COMPLETED,  // mock: immediate completion
                purchasedAt = Instant.now()
            )
        )
        return PurchaseReceiptDto(
            id          = purchase.id!!,
            courseId    = course.id!!,
            courseTitle = course.title,
            amount      = purchase.amount,
            currency    = purchase.currency,
            status      = purchase.status,
            purchasedAt = purchase.purchasedAt
        )
    }

    override fun listMyPurchases(studentUserId: UUID, pageable: Pageable): Page<PurchaseReceiptDto> {
        val student = studentRepository.findByUserId(studentUserId)
            .orElseThrow { NotFoundException("Student profile not found") }
        return purchaseRepository.findAllByStudentId(student.id!!, pageable)
            .map { p ->
                PurchaseReceiptDto(
                    id          = p.id!!,
                    courseId    = p.course.id!!,
                    courseTitle = p.course.title,
                    amount      = p.amount,
                    currency    = p.currency,
                    status      = p.status,
                    purchasedAt = p.purchasedAt
                )
            }
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private fun findTeacherCourse(teacherUserId: UUID, courseId: UUID): Course {
        val teacher = teacherRepository.findByUserId(teacherUserId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        val course = courseRepository.findById(courseId)
            .orElseThrow { NotFoundException("Course not found") }
        if (course.teacherId != teacher.id) throw ForbiddenException("Course not owned by this teacher")
        return course
    }

    private fun findUnit(unitId: UUID, courseId: UUID): CourseUnit {
        val unit = unitRepository.findById(unitId)
            .orElseThrow { NotFoundException("Unit not found") }
        if (unit.courseId != courseId) throw NotFoundException("Unit not found")
        return unit
    }

    private fun findTeacherUnit(teacherUserId: UUID, unitId: UUID): CourseUnit {
        val unit = unitRepository.findById(unitId)
            .orElseThrow { NotFoundException("Unit not found") }
        val course = courseRepository.findById(unit.courseId!!)
            .orElseThrow { NotFoundException("Course not found") }
        val teacher = teacherRepository.findByUserId(teacherUserId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        if (course.teacherId != teacher.id) throw ForbiddenException("Unit not owned by this teacher")
        return unit
    }

    private fun findLesson(lessonId: UUID, unitId: UUID): RecordedLesson {
        val lesson = lessonRepository.findById(lessonId)
            .orElseThrow { NotFoundException("Lesson not found") }
        if (lesson.unitId != unitId) throw NotFoundException("Lesson not found in this unit")
        return lesson
    }

    private fun findTeacherLesson(teacherUserId: UUID, lessonId: UUID): RecordedLesson {
        val lesson = lessonRepository.findById(lessonId)
            .orElseThrow { NotFoundException("Lesson not found") }
        val unit = unitRepository.findById(lesson.unitId!!)
            .orElseThrow { NotFoundException("Unit not found") }
        val course = courseRepository.findById(unit.courseId!!)
            .orElseThrow { NotFoundException("Course not found") }
        val teacher = teacherRepository.findByUserId(teacherUserId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        if (course.teacherId != teacher.id) throw ForbiddenException("Lesson not owned by this teacher")
        return lesson
    }

    private fun resolveStudentCourseAccess(studentUserId: UUID, courseId: UUID): Pair<com.jana.student.StudentProfile, Course> {
        val student = studentRepository.findByUserId(studentUserId)
            .orElseThrow { NotFoundException("Student profile not found") }
        val course = courseRepository.findById(courseId)
            .orElseThrow { NotFoundException("Course not found") }
        if (!course.isPublished) throw NotFoundException("Course not found")
        // Student must have COMPLETED purchase
        if (!purchaseRepository.existsByStudentIdAndCourseIdAndStatus(
                student.id!!, course.id!!, CoursePurchaseStatus.COMPLETED)) {
            throw ForbiddenException("Purchase the course to access its content")
        }
        return Pair(student, course)
    }

    private fun toDetailDto(course: Course): CourseDetailDto {
        val units = unitRepository.findAllByCourseIdOrderBySortOrder(course.id!!)
            .map { unit ->
                val lessons = lessonRepository.findAllByUnitIdOrderBySortOrder(unit.id!!)
                    .map { lesson ->
                        val hasVideo = videoRepository.findByRecordedLessonId(lesson.id!!).isPresent
                        lesson.toDto(hasVideo)
                    }
                unit.toDto(lessons)
            }
        return CourseDetailDto(
            id           = course.id!!,
            teacherId    = course.teacherId!!,
            title        = course.title,
            description  = course.description,
            thumbnailUrl = course.thumbnailUrl,
            price        = course.price,
            currency     = course.currency,
            level        = course.level,
            isPublished  = course.isPublished,
            units        = units,
            createdAt    = course.createdAt,
            updatedAt    = course.updatedAt
        )
    }

    private fun extensionOf(file: MultipartFile): String {
        val name = file.originalFilename ?: ""
        return name.substringAfterLast('.', "bin")
            .replace(Regex("[^a-zA-Z0-9]"), "")
            .take(10)
            .ifBlank { "bin" }
    }
}
