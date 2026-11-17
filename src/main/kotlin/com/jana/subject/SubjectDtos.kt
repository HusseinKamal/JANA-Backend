package com.jana.subject

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.Instant
import java.util.UUID

data class SubjectResponse(
    val id: UUID,
    val name: String,
    val description: String?,
    val imageUrl: String?,
    val status: SubjectStatus,
    val createdAt: Instant?
)

data class CreateSubjectRequest(
    @field:NotBlank @field:Size(max = 100)
    val name: String,
    val description: String? = null,
    val imageUrl: String? = null
)

data class UpdateSubjectRequest(
    @field:Size(max = 100)
    val name: String? = null,
    val description: String? = null,
    val imageUrl: String? = null,
    val status: SubjectStatus? = null
)

fun Subject.toResponse() = SubjectResponse(
    id          = id!!,
    name        = name,
    description = description,
    imageUrl    = imageUrl,
    status      = status,
    createdAt   = createdAt
)
