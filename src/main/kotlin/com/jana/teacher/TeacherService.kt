package com.jana.teacher

import com.jana.auth.UserRepository
import com.jana.common.NotFoundException
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Service
class TeacherService(
    private val teacherRepository: TeacherRepository,
    private val userRepository: UserRepository
) {

    fun getMyProfile(userId: UUID): TeacherProfileResponse {
        val user = userRepository.findById(userId)
            .orElseThrow { NotFoundException("User not found") }

        val profile = teacherRepository.findByUserId(userId)
            .orElseGet {
                teacherRepository.save(
                    TeacherProfile(user = user, approvalStatus = TeacherApprovalStatus.PENDING)
                )
            }

        return toFullResponse(profile)
    }

    @Transactional
    fun updateMyProfile(userId: UUID, req: UpdateTeacherProfileRequest): TeacherProfileResponse {
        val user = userRepository.findById(userId)
            .orElseThrow { NotFoundException("User not found") }

        val profile = teacherRepository.findByUserId(userId)
            .orElseGet { TeacherProfile(user = user, approvalStatus = TeacherApprovalStatus.PENDING) }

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

    fun getPublicProfile(userId: UUID): TeacherSummaryResponse {
        val profile = teacherRepository.findByUserId(userId)
            .orElseThrow { NotFoundException("Teacher not found") }

        if (profile.approvalStatus != TeacherApprovalStatus.APPROVED) {
            throw NotFoundException("Teacher not found")
        }

        return toSummaryResponse(profile)
    }

    fun listApprovedTeachers(pageable: Pageable): Page<TeacherSummaryResponse> =
        teacherRepository.findAllByApprovalStatus(TeacherApprovalStatus.APPROVED, pageable)
            .map { toSummaryResponse(it) }

    private fun toFullResponse(profile: TeacherProfile): TeacherProfileResponse {
        val user = profile.user
        return TeacherProfileResponse(
            userId          = user.id!!,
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
            emailVerified   = user.emailVerified
        )
    }

    private fun toSummaryResponse(profile: TeacherProfile): TeacherSummaryResponse {
        val user = profile.user
        return TeacherSummaryResponse(
            userId          = user.id!!,
            fullName        = user.fullName,
            avatarUrl       = user.avatarUrl,
            bio             = profile.bio,
            profileImage    = profile.profileImage,
            experienceYears = profile.experienceYears,
            averageRating   = profile.averageRating,
            timezone        = profile.timezone
        )
    }
}
