package com.jana.upload

import com.jana.auth.User
import com.jana.common.BaseEntity
import com.jana.lesson.Lesson
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table

@Entity
@Table(name = "lesson_materials")
class LessonMaterial(

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "lesson_id", nullable = false)
    var lesson: Lesson,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "uploaded_by", nullable = false)
    var uploadedBy: User,

    @Column(name = "file_name", nullable = false, length = 255)
    var fileName: String,

    @Column(name = "file_url", nullable = false, columnDefinition = "TEXT")
    var fileUrl: String,

    @Column(name = "file_type", nullable = false, length = 50)
    var fileType: String,

    @Column(name = "file_size", nullable = false)
    var fileSize: Long,

    @Column(columnDefinition = "TEXT")
    var description: String? = null

) : BaseEntity()
