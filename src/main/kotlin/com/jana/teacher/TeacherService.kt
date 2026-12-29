package com.jana.teacher

import com.jana.auth.User
import com.jana.auth.UserRepository
import com.jana.common.BadRequestException
import com.jana.common.ConflictException
import com.jana.common.NotFoundException
import com.jana.review.ReviewRepository
import com.jana.subject.Subject
import com.jana.subject.SubjectRepository
import com.jana.subject.SubjectResponse
import com.jana.subject.SubjectStatus
import com.jana.subject.toResponse
import jakarta.persistence.criteria.Predicate
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.domain.Specification
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID

@Service
@Transactional
class TeacherService(
    private val teacherRepository: TeacherRepository,
    private val userRepository: UserRepository,
    private val subjectRepository: SubjectRepository,
    private val teacherSubjectRepository: TeacherSubjectRepository,
    private val reviewRepository: ReviewRepository,
    private val teacherCodeGenerator: TeacherCodeGenerator
) {

    @Transactional(readOnly = true)
    fun getMyProfile(userId: UUID): TeacherProfileResponse {
        val user = userRepository.findById(userId)
            .orElseThrow { NotFoundException("User not found") }

        val profile = teacherRepository.findByUserId(userId)
            .orElseGet {
                teacherRepository.save(
                    TeacherProfile(user = user, teacherCode = teacherCodeGenerator.generate(), approvalStatus = TeacherApprovalStatus.PENDING)
                )
            }

        return toFullResponse(profile)
    }

    fun updateMyProfile(userId: UUID, req: UpdateTeacherProfileRequest): TeacherProfileResponse {
        val user = userRepository.findById(userId)
            .orElseThrow { NotFoundException("User not found") }

        val profile = teacherRepository.findByUserId(userId)
            .orElseGet { TeacherProfile(user = user, teacherCode = teacherCodeGenerator.generate(), approvalStatus = TeacherApprovalStatus.PENDING) }

        req.fullName?.let { user.fullName = it }
        req.avatarUrl?.let { user.avatarUrl = it }
        req.bio?.let { profile.bio = it }
        req.profileImage?.let { profile.profileImage = it }
        req.qualifications?.let { profile.qualifications = it }
        req.experienceYears?.let { profile.experienceYears = it }
        req.timezone?.let { profile.timezone = it }

        userRepository.save(user)
        teacherRepository.save(profile)

        return toFullResponse(profile)
    }

    @Transactional(readOnly = true)
    fun getPublicProfile(teacherProfileId: UUID): TeacherPublicResponse {
        val profile = teacherRepository.findById(teacherProfileId)
            .orElseThrow { NotFoundException("Teacher not found") }
        if (profile.approvalStatus != TeacherApprovalStatus.APPROVED)
            throw NotFoundException("Teacher not found")
        val subjects = teacherSubjectRepository.findAllByTeacherId(profile.id!!)
            .map { it.subject.toSubjectSummary() }
        val reviewCount = reviewRepository.countByTeacherProfileId(profile.id!!).toInt()
        return toPublicResponse(profile, subjects, reviewCount)
    }

    @Transactional(readOnly = true)
    fun browseTeachers(
        subjectId: UUID?,
        search: String?,
        minRating: BigDecimal?,
        pageable: Pageable
    ): Page<TeacherSummaryResponse> {
        val spec = buildBrowseSpec(subjectId, search, minRating)
        return teacherRepository.findAll(spec, pageable).map { profile ->
            val subjects = teacherSubjectRepository.findAllByTeacherId(profile.id!!)
                .map { it.subject.toSubjectSummary() }
            toSummaryResponse(profile, subjects)
        }
    }

    private fun buildBrowseSpec(
        subjectId: UUID?,
        search: String?,
        minRating: BigDecimal?
    ): Specification<TeacherProfile> = Specification { root, query, cb ->
        val predicates = mutableListOf<Predicate>()

        // Always APPROVED only
        predicates += cb.equal(
            root.get<TeacherApprovalStatus>("approvalStatus"),
            TeacherApprovalStatus.APPROVED
        )

        // Filter by subject via subquery on teacher_subjects
        if (subjectId != null) {
            val sub    = query!!.subquery(UUID::class.java)
            val tsRoot = sub.from(TeacherSubject::class.java)
            sub.select(tsRoot.get<TeacherProfile>("teacher").get("id"))
            sub.where(cb.equal(
                tsRoot.get<Subject>("subject").get<UUID>("id"), subjectId
            ))
            predicates += root.get<UUID>("id").`in`(sub)
        }

        // Full-text search on user.fullName
        if (!search.isNullOrBlank()) {
            val userJoin = root.join<TeacherProfile, User>("user")
            predicates += cb.like(
                cb.lower(userJoin.get("fullName")),
                "%${search.lowercase()}%"
            )
        }

        // Minimum rating filter
        if (minRating != null) {
            predicates += cb.greaterThanOrEqualTo(
                root.get("averageRating"), minRating
            )
        }

        cb.and(*predicates.toTypedArray())
    }

    fun addSubject(userId: UUID, subjectId: UUID): SubjectResponse {
        val profile = teacherRepository.findByUserId(userId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        val subject = subjectRepository.findById(subjectId)
            .orElseThrow { NotFoundException("Subject not found") }
        if (subject.status == SubjectStatus.INACTIVE)
            throw BadRequestException("Subject is not active")
        if (teacherSubjectRepository.existsByTeacherIdAndSubjectId(profile.id!!, subjectId))
            throw ConflictException("Teacher is already assigned to this subject")
        teacherSubjectRepository.save(TeacherSubject(teacher = profile, subject = subject))
        return subject.toResponse()
    }

    fun removeSubject(userId: UUID, subjectId: UUID) {
        val profile = teacherRepository.findByUserId(userId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        if (!teacherSubjectRepository.existsByTeacherIdAndSubjectId(profile.id!!, subjectId))
            throw NotFoundException("Subject not linked to this teacher")
        teacherSubjectRepository.deleteByTeacherIdAndSubjectId(profile.id!!, subjectId)
    }

    @Transactional(readOnly = true)
    fun getMySubjects(userId: UUID): List<SubjectResponse> {
        val profile = teacherRepository.findByUserId(userId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        return teacherSubjectRepository.findAllByTeacherId(profile.id!!)
            .map { it.subject.toResponse() }
    }

    fun recalculateAverageRating(teacherProfileId: UUID) {
        val profile = teacherRepository.findById(teacherProfileId)
            .orElseThrow { NotFoundException("Teacher not found") }
        val avg = reviewRepository.avgRatingByTeacher(teacherProfileId)
        profile.averageRating = avg?.let {
            BigDecimal(it).setScale(2, RoundingMode.HALF_UP)
        } ?: BigDecimal.ZERO.setScale(2)
        teacherRepository.save(profile)
    }

    // ── Private mapping helpers ────────────────────────────────────────────────

    private fun toFullResponse(profile: TeacherProfile): TeacherProfileResponse {
        val user = profile.user
        return TeacherProfileResponse(
            userId          = user.id!!,
            teacherCode     = profile.teacherCode,
            email           = user.email,
            fullName        = user.fullName,
            avatarUrl       = user.avatarUrl,
            bio             = profile.bio,
            profileImage    = profile.profileImage,
            qualifications  = profile.qualifications,
            experienceYears = profile.experienceYears,
            timezone        = profile.timezone,
            approvalStatus  = profile.approvalStatus,
            averageRating   = profile.averageRating,
            emailVerified   = user.emailVerified,
            revenueSharePct = profile.revenueSharePct
        )
    }

    private fun toSummaryResponse(
        profile: TeacherProfile,
        subjects: List<SubjectSummary>
    ) = TeacherSummaryResponse(
        id            = profile.id!!,
        userId        = profile.user.id!!,
        teacherCode   = profile.teacherCode,
        fullName      = profile.user.fullName,
        profileImage  = profile.profileImage,
        averageRating = profile.averageRating,
        subjects      = subjects
    )

    private fun toPublicResponse(
        profile: TeacherProfile,
        subjects: List<SubjectSummary>,
        reviewCount: Int? = null
    ) = TeacherPublicResponse(
        id              = profile.id!!,
        userId          = profile.user.id!!,
        teacherCode     = profile.teacherCode,
        fullName        = profile.user.fullName,
        bio             = profile.bio,
        profileImage    = profile.profileImage,
        qualifications  = profile.qualifications,
        experienceYears = profile.experienceYears,
        timezone        = profile.timezone,
        averageRating   = profile.averageRating,
        reviewCount     = reviewCount,
        approvalStatus  = profile.approvalStatus,
        subjects        = subjects
    )
}
