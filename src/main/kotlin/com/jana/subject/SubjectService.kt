package com.jana.subject

import com.jana.common.BadRequestException
import com.jana.common.ConflictException
import com.jana.common.NotFoundException
import com.jana.teacher.TeacherProfile
import com.jana.teacher.TeacherRepository
import com.jana.teacher.TeacherSubjectRepository
import com.jana.teacher.TeacherApprovalStatus
import com.jana.teacher.TeacherSummaryResponse
import com.jana.teacher.toSubjectSummary
import jakarta.persistence.criteria.Predicate
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Service
class SubjectService(
    private val subjectRepository: SubjectRepository,
    private val teacherSubjectRepository: TeacherSubjectRepository,
    private val teacherRepository: TeacherRepository
) {

    fun getAllActive(): List<SubjectResponse> =
        subjectRepository.findAllByStatusOrderByName(SubjectStatus.ACTIVE).map { it.toResponse() }

    fun getAll(): List<SubjectResponse> =
        subjectRepository.findAll(Sort.by("name")).map { it.toResponse() }

    fun getById(id: UUID): SubjectResponse =
        subjectRepository.findById(id)
            .orElseThrow { NotFoundException("Subject not found") }
            .toResponse()

    fun getTeachersBySubject(subjectId: UUID, pageable: Pageable): Page<TeacherSummaryResponse> {
        subjectRepository.findById(subjectId)
            .orElseThrow { NotFoundException("Subject not found") }

        val spec = Specification<TeacherProfile> { root, query, cb ->
            val predicates = mutableListOf<Predicate>()

            // Only APPROVED teachers
            predicates += cb.equal(
                root.get<TeacherApprovalStatus>("approvalStatus"),
                TeacherApprovalStatus.APPROVED
            )

            // Teacher must be linked to this subject via subquery
            val sub = query!!.subquery(UUID::class.java)
            val tsRoot = sub.from(com.jana.teacher.TeacherSubject::class.java)
            sub.select(tsRoot.get<TeacherProfile>("teacher").get("id"))
            sub.where(cb.equal(
                tsRoot.get<com.jana.subject.Subject>("subject").get<UUID>("id"), subjectId
            ))
            predicates += root.get<UUID>("id").`in`(sub)

            cb.and(*predicates.toTypedArray())
        }

        return teacherRepository.findAll(spec, pageable).map { profile ->
            val subjects = teacherSubjectRepository.findAllByTeacherId(profile.id!!)
                .map { it.subject.toSubjectSummary() }
            TeacherSummaryResponse(
                id            = profile.id!!,
                userId        = profile.user.id!!,
                teacherCode   = profile.teacherCode,
                fullName      = profile.user.fullName,
                profileImage  = profile.profileImage,
                averageRating = profile.averageRating,
                subjects      = subjects
            )
        }
    }

    @Transactional
    fun create(req: CreateSubjectRequest): SubjectResponse {
        if (subjectRepository.existsByNameIgnoreCase(req.name))
            throw ConflictException("Subject with this name already exists")
        val subject = subjectRepository.save(
            Subject(
                name        = req.name.trim(),
                description = req.description,
                imageUrl    = req.imageUrl
            )
        )
        return subject.toResponse()
    }

    @Transactional
    fun update(id: UUID, req: UpdateSubjectRequest): SubjectResponse {
        val subject = subjectRepository.findById(id)
            .orElseThrow { NotFoundException("Subject not found") }

        if (req.name != null &&
            !req.name.equals(subject.name, ignoreCase = true) &&
            subjectRepository.existsByNameIgnoreCase(req.name)
        ) {
            throw ConflictException("Subject with this name already exists")
        }

        req.name?.let        { subject.name        = it.trim() }
        req.description?.let { subject.description = it }
        req.imageUrl?.let    { subject.imageUrl    = it }
        req.status?.let      { subject.status      = it }

        return subjectRepository.save(subject).toResponse()
    }

    @Transactional
    fun delete(id: UUID) {
        val subject = subjectRepository.findById(id)
            .orElseThrow { NotFoundException("Subject not found") }
        if (teacherSubjectRepository.countBySubjectId(id) > 0)
            throw BadRequestException("Cannot delete a subject that has teachers assigned")
        subjectRepository.delete(subject)
    }
}
