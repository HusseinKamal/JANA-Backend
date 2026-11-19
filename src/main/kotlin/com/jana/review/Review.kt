package com.jana.review

import com.jana.auth.User
import com.jana.common.BaseEntity
import com.jana.lesson.Lesson
import com.jana.teacher.TeacherProfile
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table

@Entity
@Table(name = "reviews")
class Review(

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "lesson_id", nullable = false)
    var lesson: Lesson,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "student_id", nullable = false)
    var student: User,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "teacher_id", nullable = false)
    var teacher: TeacherProfile,

    @Column(nullable = false)
    var rating: Short,

    @Column(columnDefinition = "TEXT")
    var comment: String? = null,

) : BaseEntity()
