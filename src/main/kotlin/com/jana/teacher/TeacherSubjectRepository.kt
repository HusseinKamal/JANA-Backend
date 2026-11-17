package com.jana.teacher

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.Optional
import java.util.UUID

interface TeacherSubjectRepository : JpaRepository<TeacherSubject, UUID> {

    @Query("SELECT ts FROM TeacherSubject ts JOIN FETCH ts.subject WHERE ts.teacher.id = :teacherId")
    fun findAllByTeacherId(@Param("teacherId") teacherId: UUID): List<TeacherSubject>

    fun findByTeacherIdAndSubjectId(teacherId: UUID, subjectId: UUID): Optional<TeacherSubject>
    fun existsByTeacherIdAndSubjectId(teacherId: UUID, subjectId: UUID): Boolean
    fun deleteByTeacherIdAndSubjectId(teacherId: UUID, subjectId: UUID)
    fun countBySubjectId(subjectId: UUID): Long
}
