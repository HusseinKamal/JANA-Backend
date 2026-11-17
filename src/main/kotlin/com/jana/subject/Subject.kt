package com.jana.subject

import com.jana.common.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table

enum class SubjectStatus { ACTIVE, INACTIVE }

@Entity
@Table(name = "subjects")
class Subject(
    @Column(nullable = false, unique = true, length = 100)
    var name: String,

    @Column(columnDefinition = "TEXT")
    var description: String? = null,

    @Column(name = "image_url")
    var imageUrl: String? = null,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: SubjectStatus = SubjectStatus.ACTIVE
) : BaseEntity()
