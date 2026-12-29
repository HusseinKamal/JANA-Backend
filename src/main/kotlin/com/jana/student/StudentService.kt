package com.jana.student

import com.jana.auth.UserRepository
import com.jana.common.NotFoundException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Service
@Transactional
class StudentService(
    private val studentRepository: StudentRepository,
    private val userRepository: UserRepository
) {

    @Transactional(readOnly = true)
    fun getMyProfile(userId: UUID): StudentProfileResponse {
        val user = userRepository.findById(userId)
            .orElseThrow { NotFoundException("User not found") }

        val profile = studentRepository.findByUserId(userId)
            .orElseGet { studentRepository.save(StudentProfile(user = user)) }

        return toResponse(profile)
    }

    fun updateMyProfile(userId: UUID, req: UpdateStudentProfileRequest): StudentProfileResponse {
        val user = userRepository.findById(userId)
            .orElseThrow { NotFoundException("User not found") }

        val profile = studentRepository.findByUserId(userId)
            .orElseGet { StudentProfile(user = user) }

        req.fullName?.let { user.fullName = it }
        req.avatarUrl?.let { user.avatarUrl = it }
        req.profileImage?.let { profile.profileImage = it }
        req.timezone?.let { profile.timezone = it }
        req.preferredLanguage?.let { profile.preferredLanguage = it }
        req.bio?.let { profile.bio = it }

        userRepository.save(user)
        studentRepository.save(profile)

        return toResponse(profile)
    }

    private fun toResponse(profile: StudentProfile): StudentProfileResponse {
        val user = profile.user
        return StudentProfileResponse(
            userId           = user.id!!,
            email            = user.email,
            fullName         = user.fullName,
            avatarUrl        = user.avatarUrl,
            profileImage     = profile.profileImage,
            timezone         = profile.timezone,
            preferredLanguage = profile.preferredLanguage,
            bio              = profile.bio,
            emailVerified    = user.emailVerified
        )
    }
}
