package com.jana.ai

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
@Table(name = "ai_conversations")
class AiConversation(

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "student_id", nullable = false)
    var student: User,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "lesson_id")
    var lesson: Lesson? = null,

    @Column(nullable = false, length = 255)
    var title: String

) : BaseEntity()
