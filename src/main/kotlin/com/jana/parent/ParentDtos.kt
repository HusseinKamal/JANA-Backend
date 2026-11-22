package com.jana.parent

import java.time.Instant
import java.util.UUID

data class LinkChildRequest(
    val email: String? = null,
    val phone: String? = null
)

data class ChildSummaryDto(
    val parentStudentId: UUID,
    val studentProfileId: UUID,
    val studentUserId: UUID,
    val fullName: String?,
    val email: String,
    val verified: Boolean,
    val linkedAt: Instant?
)

fun ParentStudent.toChildSummaryDto() = ChildSummaryDto(
    parentStudentId  = id!!,
    studentProfileId = student.id!!,
    studentUserId    = student.user.id!!,
    fullName         = student.user.fullName,
    email            = student.user.email,
    verified         = verified,
    linkedAt         = createdAt
)
