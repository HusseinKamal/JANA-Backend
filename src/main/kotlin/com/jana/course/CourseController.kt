package com.jana.course

import com.jana.teacher.TeacherIdResolver
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@Tag(name = "Courses")
class CourseController(
    private val courseService: CourseService,
    private val teacherIdResolver: TeacherIdResolver
) {

    // ── Teacher course CRUD ───────────────────────────────────────────────────

    @Operation(summary = "Teacher creates a course")
    @PostMapping("/api/v1/courses")
    @PreAuthorize("hasRole('TEACHER')")
    fun createCourse(
        auth: Authentication,
        @Valid @RequestBody request: CreateCourseRequest
    ): ResponseEntity<CourseSummaryDto> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(courseService.createCourse(auth.userId(), request))

    @Operation(summary = "Teacher lists own courses")
    @GetMapping("/api/v1/courses")
    @PreAuthorize("hasRole('TEACHER')")
    fun listMyCourses(
        auth: Authentication,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<CourseSummaryDto>> =
        ResponseEntity.ok(courseService.listMyCourses(auth.userId(), PageRequest.of(page, size)))

    @Operation(summary = "Teacher views own course detail")
    @GetMapping("/api/v1/courses/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    fun getMyCourse(
        auth: Authentication,
        @PathVariable id: UUID
    ): ResponseEntity<CourseDetailDto> =
        ResponseEntity.ok(courseService.getMyCourse(auth.userId(), id))

    @Operation(summary = "Teacher updates a course")
    @PutMapping("/api/v1/courses/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    fun updateCourse(
        auth: Authentication,
        @PathVariable id: UUID,
        @Valid @RequestBody request: UpdateCourseRequest
    ): ResponseEntity<CourseSummaryDto> =
        ResponseEntity.ok(courseService.updateCourse(auth.userId(), id, request))

    @Operation(summary = "Teacher deletes a course")
    @DeleteMapping("/api/v1/courses/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    fun deleteCourse(
        auth: Authentication,
        @PathVariable id: UUID
    ): ResponseEntity<Void> {
        courseService.deleteCourse(auth.userId(), id)
        return ResponseEntity.noContent().build()
    }

    @Operation(summary = "Teacher publishes a course")
    @PostMapping("/api/v1/courses/{id}/publish")
    @PreAuthorize("hasRole('TEACHER')")
    fun publishCourse(
        auth: Authentication,
        @PathVariable id: UUID
    ): ResponseEntity<CourseSummaryDto> =
        ResponseEntity.ok(courseService.publishCourse(auth.userId(), id))

    // ── Public / student course read ──────────────────────────────────────────

    @Operation(summary = "List published courses for a teacher (public)")
    @GetMapping("/api/v1/teachers/{teacherId}/courses")
    fun listPublishedCourses(
        @Parameter(description = "Teacher UUID or 4-character teacher code") @PathVariable teacherId: String,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<CourseSummaryDto>> =
        ResponseEntity.ok(
            courseService.listPublishedCourses(teacherIdResolver.resolve(teacherId), PageRequest.of(page, size))
        )

    @Operation(summary = "Get published course detail (public)")
    @GetMapping("/api/v1/teachers/{teacherId}/courses/{id}")
    fun getPublishedCourse(
        @Parameter(description = "Teacher UUID or 4-character teacher code") @PathVariable teacherId: String,
        @PathVariable id: UUID
    ): ResponseEntity<CourseDetailDto> =
        ResponseEntity.ok(courseService.getPublishedCourse(teacherIdResolver.resolve(teacherId), id))

    // ── Teacher unit CRUD ─────────────────────────────────────────────────────

    @Operation(summary = "Teacher creates a unit in a course")
    @PostMapping("/api/v1/courses/{courseId}/units")
    @PreAuthorize("hasRole('TEACHER')")
    fun createUnit(
        auth: Authentication,
        @PathVariable courseId: UUID,
        @Valid @RequestBody request: CreateUnitRequest
    ): ResponseEntity<UnitDto> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(courseService.createUnit(auth.userId(), courseId, request))

    @Operation(summary = "Teacher lists units in a course")
    @GetMapping("/api/v1/courses/{courseId}/units")
    @PreAuthorize("hasRole('TEACHER')")
    fun listUnits(
        auth: Authentication,
        @PathVariable courseId: UUID
    ): ResponseEntity<List<UnitDto>> =
        ResponseEntity.ok(courseService.listUnits(auth.userId(), courseId))

    @Operation(summary = "Teacher updates a unit")
    @PutMapping("/api/v1/courses/{courseId}/units/{unitId}")
    @PreAuthorize("hasRole('TEACHER')")
    fun updateUnit(
        auth: Authentication,
        @PathVariable courseId: UUID,
        @PathVariable unitId: UUID,
        @Valid @RequestBody request: UpdateUnitRequest
    ): ResponseEntity<UnitDto> =
        ResponseEntity.ok(courseService.updateUnit(auth.userId(), courseId, unitId, request))

    @Operation(summary = "Teacher deletes a unit")
    @DeleteMapping("/api/v1/courses/{courseId}/units/{unitId}")
    @PreAuthorize("hasRole('TEACHER')")
    fun deleteUnit(
        auth: Authentication,
        @PathVariable courseId: UUID,
        @PathVariable unitId: UUID
    ): ResponseEntity<Void> {
        courseService.deleteUnit(auth.userId(), courseId, unitId)
        return ResponseEntity.noContent().build()
    }

    // ── Teacher lesson CRUD ───────────────────────────────────────────────────

    @Operation(summary = "Teacher creates a lesson in a unit")
    @PostMapping("/api/v1/units/{unitId}/lessons")
    @PreAuthorize("hasRole('TEACHER')")
    fun createLesson(
        auth: Authentication,
        @PathVariable unitId: UUID,
        @Valid @RequestBody request: CreateRecordedLessonRequest
    ): ResponseEntity<RecordedLessonDto> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(courseService.createLesson(auth.userId(), unitId, request))

    @Operation(summary = "Teacher lists lessons in a unit")
    @GetMapping("/api/v1/units/{unitId}/lessons")
    @PreAuthorize("hasRole('TEACHER')")
    fun listLessons(
        auth: Authentication,
        @PathVariable unitId: UUID
    ): ResponseEntity<List<RecordedLessonDto>> =
        ResponseEntity.ok(courseService.listLessons(auth.userId(), unitId))

    @Operation(summary = "Teacher updates a lesson")
    @PutMapping("/api/v1/units/{unitId}/lessons/{lessonId}")
    @PreAuthorize("hasRole('TEACHER')")
    fun updateLesson(
        auth: Authentication,
        @PathVariable unitId: UUID,
        @PathVariable lessonId: UUID,
        @Valid @RequestBody request: UpdateRecordedLessonRequest
    ): ResponseEntity<RecordedLessonDto> =
        ResponseEntity.ok(courseService.updateLesson(auth.userId(), unitId, lessonId, request))

    @Operation(summary = "Teacher deletes a lesson")
    @DeleteMapping("/api/v1/units/{unitId}/lessons/{lessonId}")
    @PreAuthorize("hasRole('TEACHER')")
    fun deleteLesson(
        auth: Authentication,
        @PathVariable unitId: UUID,
        @PathVariable lessonId: UUID
    ): ResponseEntity<Void> {
        courseService.deleteLesson(auth.userId(), unitId, lessonId)
        return ResponseEntity.noContent().build()
    }

    // ── Student lesson read ───────────────────────────────────────────────────

    @Operation(summary = "Student lists lessons in a unit (must have purchased the course)")
    @GetMapping("/api/v1/courses/{courseId}/units/{unitId}/lessons")
    @PreAuthorize("hasRole('STUDENT')")
    fun listLessonsForStudent(
        auth: Authentication,
        @PathVariable courseId: UUID,
        @PathVariable unitId: UUID
    ): ResponseEntity<List<RecordedLessonDto>> =
        ResponseEntity.ok(courseService.listLessonsForStudent(auth.userId(), courseId, unitId))

    @Operation(summary = "Student views a lesson detail")
    @GetMapping("/api/v1/courses/{courseId}/units/{unitId}/lessons/{lessonId}")
    @PreAuthorize("hasRole('STUDENT')")
    fun getLessonForStudent(
        auth: Authentication,
        @PathVariable courseId: UUID,
        @PathVariable unitId: UUID,
        @PathVariable lessonId: UUID
    ): ResponseEntity<RecordedLessonDto> =
        ResponseEntity.ok(courseService.getLessonForStudent(auth.userId(), courseId, unitId, lessonId))

    // ── Video management ──────────────────────────────────────────────────────

    @Operation(summary = "Teacher uploads a video to a lesson")
    @PostMapping("/api/v1/lessons/{lessonId}/video", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    @PreAuthorize("hasRole('TEACHER')")
    fun uploadVideo(
        auth: Authentication,
        @PathVariable lessonId: UUID,
        @RequestParam("file") file: MultipartFile
    ): ResponseEntity<VideoDto> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(courseService.uploadVideo(auth.userId(), lessonId, file))

    @Operation(summary = "Teacher deletes a lesson video")
    @DeleteMapping("/api/v1/lessons/{lessonId}/video")
    @PreAuthorize("hasRole('TEACHER')")
    fun deleteVideo(
        auth: Authentication,
        @PathVariable lessonId: UUID
    ): ResponseEntity<Void> {
        courseService.deleteVideo(auth.userId(), lessonId)
        return ResponseEntity.noContent().build()
    }

    // ── File attachment management ────────────────────────────────────────────

    @Operation(summary = "Teacher attaches a file to a lesson")
    @PostMapping("/api/v1/lessons/{lessonId}/files", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    @PreAuthorize("hasRole('TEACHER')")
    fun uploadFile(
        auth: Authentication,
        @PathVariable lessonId: UUID,
        @RequestParam("file") file: MultipartFile
    ): ResponseEntity<LessonFileDto> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(courseService.uploadFile(auth.userId(), lessonId, file))

    @Operation(summary = "Teacher deletes a lesson file")
    @DeleteMapping("/api/v1/lessons/{lessonId}/files/{fileId}")
    @PreAuthorize("hasRole('TEACHER')")
    fun deleteFile(
        auth: Authentication,
        @PathVariable lessonId: UUID,
        @PathVariable fileId: UUID
    ): ResponseEntity<Void> {
        courseService.deleteFile(auth.userId(), lessonId, fileId)
        return ResponseEntity.noContent().build()
    }

    @Operation(summary = "Student lists downloadable files for a lesson")
    @GetMapping("/api/v1/lessons/{lessonId}/files")
    @PreAuthorize("hasRole('STUDENT')")
    fun listFilesForStudent(
        auth: Authentication,
        @PathVariable lessonId: UUID
    ): ResponseEntity<List<LessonFileDto>> =
        ResponseEntity.ok(courseService.listFilesForStudent(auth.userId(), lessonId))

    // ── Purchase ──────────────────────────────────────────────────────────────

    @Operation(summary = "Student purchases a course")
    @PostMapping("/api/v1/courses/{courseId}/purchase")
    @PreAuthorize("hasRole('STUDENT')")
    fun purchaseCourse(
        auth: Authentication,
        @PathVariable courseId: UUID
    ): ResponseEntity<PurchaseReceiptDto> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(courseService.purchaseCourse(auth.userId(), courseId))

    @Operation(summary = "Student lists their purchased courses")
    @GetMapping("/api/v1/my/purchases")
    @PreAuthorize("hasRole('STUDENT')")
    fun listMyPurchases(
        auth: Authentication,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<PurchaseReceiptDto>> =
        ResponseEntity.ok(courseService.listMyPurchases(auth.userId(), PageRequest.of(page, size)))
}
