package com.jana.enrollment

import com.jana.student.StudentProfile
import com.jana.teacher.TeacherProfile
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import org.hibernate.annotations.CreationTimestamp
import java.time.Instant
import java.util.UUID

enum class TeacherStudentStatus { ACTIVE, WITHDRAWN }

@Entity
@Table(name = "teacher_students")
class TeacherStudent(
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "teacher_id", nullable = false)
    var teacher: TeacherProfile,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "student_id", nullable = false)
    var student: StudentProfile,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: TeacherStudentStatus = TeacherStudentStatus.ACTIVE,

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,

    @CreationTimestamp
    @Column(name = "enrolled_at", updatable = false, nullable = false)
    var enrolledAt: Instant? = null
)
