package com.jana.messaging

import com.jana.auth.UserRepository
import com.jana.auth.UserRole
import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import com.jana.student.StudentProfile
import com.jana.student.StudentRepository
import com.jana.teacher.TeacherRepository
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.messaging.simp.SimpMessagingTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.UUID

@Service
class MessagingServiceImpl(
    private val conversationRepository: ConversationRepository,
    private val messageRepository: MessageRepository,
    private val userRepository: UserRepository,
    private val teacherRepository: TeacherRepository,
    private val studentRepository: StudentRepository,
    private val messagingTemplate: SimpMessagingTemplate
) : MessagingService {

    @Transactional
    override fun getOrCreateConversation(callerUserId: UUID, otherUserId: UUID): ConversationDto {
        val caller = userRepository.findById(callerUserId)
            .orElseThrow { NotFoundException("User not found") }

        // Allow passing teacherProfileId directly as otherUserId
        val targetUser = userRepository.findById(otherUserId).orElseGet {
            teacherRepository.findById(otherUserId)
                .map { it.user }
                .orElseThrow { NotFoundException("Other user or teacher profile not found for ID $otherUserId") }
        }

        // Determine teacher and student from roles
        val (teacherUser, studentUser) = when {
            caller.role == UserRole.TEACHER && targetUser.role == UserRole.STUDENT -> Pair(caller, targetUser)
            caller.role == UserRole.STUDENT && targetUser.role == UserRole.TEACHER -> Pair(targetUser, caller)
            else -> throw ForbiddenException("Conversations are only between teachers and students")
        }

        val teacher = teacherRepository.findByUserId(teacherUser.id!!)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        val student = studentRepository.findByUserId(studentUser.id!!)
            .orElseGet { studentRepository.save(StudentProfile(user = studentUser)) }

        val existing = conversationRepository.findByTeacherIdAndStudentId(teacher.id!!, student.id!!)
        if (existing.isPresent) {
            return toConversationDto(existing.get(), callerUserId)
        }

        val conversation = conversationRepository.save(
            Conversation(teacher = teacher, student = student)
        )
        return toConversationDto(conversation, callerUserId)
    }

    override fun listConversations(callerUserId: UUID): List<ConversationDto> {
        val caller = userRepository.findById(callerUserId)
            .orElseThrow { NotFoundException("User not found") }

        val teacherProfileId = if (caller.role == UserRole.TEACHER)
            teacherRepository.findByUserId(callerUserId).map { it.id }.orElse(null)
        else null

        val studentProfileId = if (caller.role == UserRole.STUDENT)
            studentRepository.findByUserId(callerUserId).map { it.id }.orElse(null)
        else null

        return conversationRepository.findByParticipant(teacherProfileId, studentProfileId)
            .map { toConversationDto(it, callerUserId) }
    }

    @Transactional
    override fun getMessages(callerUserId: UUID, conversationId: UUID, pageable: Pageable): Page<MessageDto> {
        val conversation = resolveConversation(callerUserId, conversationId)
        return messageRepository.findAllByConversationIdOrderByCreatedAtDesc(conversation.id!!, pageable)
            .map { it.toDto() }
    }

    @Transactional
    override fun sendMessage(callerUserId: UUID, conversationId: UUID, content: String): MessageDto {
        val conversation = resolveConversation(callerUserId, conversationId)

        val sender = userRepository.findById(callerUserId)
            .orElseThrow { NotFoundException("User not found") }

        val message = messageRepository.save(
            Message(conversation = conversation, sender = sender, content = content)
        )
        conversation.lastMessageAt = Instant.now()
        conversationRepository.save(conversation)

        val dto = message.toDto()
        // Broadcast via WebSocket
        messagingTemplate.convertAndSend("/topic/conversations/${conversation.id}", dto)
        return dto
    }

    @Transactional
    override fun markRead(callerUserId: UUID, conversationId: UUID) {
        val conversation = resolveConversation(callerUserId, conversationId)
        messageRepository.markAllReadInConversation(conversation.id!!, callerUserId)
    }

    // ── Private helpers ────────────────(Auto-create conversation if missing)─────

    private fun resolveConversation(callerUserId: UUID, id: UUID): Conversation {
        // 1. Try finding by conversation primary key ID directly
        val byId = conversationRepository.findById(id)
        if (byId.isPresent) {
            val conv = byId.get()
            assertParticipant(callerUserId, conv)
            return conv
        }

        // 2. Try as teacherProfileId
        val caller = userRepository.findById(callerUserId)
            .orElseThrow { NotFoundException("User not found") }

        val teacherProfileOpt = teacherRepository.findById(id)
        if (teacherProfileOpt.isPresent && caller.role == UserRole.STUDENT) {
            val teacher = teacherProfileOpt.get()
            val student = studentRepository.findByUserId(callerUserId).orElseGet {
                studentRepository.save(StudentProfile(user = caller))
            }
            val existing = conversationRepository.findByTeacherIdAndStudentId(teacher.id!!, student.id!!)
            return if (existing.isPresent) {
                existing.get()
            } else {
                conversationRepository.save(Conversation(teacher = teacher, student = student))
            }
        }

        // 3. Try as otherUserId (User ID)
        val otherUserOpt = userRepository.findById(id)
        if (otherUserOpt.isPresent) {
            val other = otherUserOpt.get()
            val (teacherUser, studentUser) = when {
                caller.role == UserRole.TEACHER && other.role == UserRole.STUDENT -> Pair(caller, other)
                caller.role == UserRole.STUDENT && other.role == UserRole.TEACHER -> Pair(other, caller)
                else -> throw ForbiddenException("Conversations are only between teachers and students")
            }

            val teacher = teacherRepository.findByUserId(teacherUser.id!!)
                .orElseThrow { NotFoundException("Teacher profile not found") }
            val student = studentRepository.findByUserId(studentUser.id!!)
                .orElseGet { studentRepository.save(StudentProfile(user = studentUser)) }

            val existing = conversationRepository.findByTeacherIdAndStudentId(teacher.id!!, student.id!!)
            return if (existing.isPresent) {
                existing.get()
            } else {
                conversationRepository.save(Conversation(teacher = teacher, student = student))
            }
        }

        throw NotFoundException("Conversation not found for ID $id")
    }

    private fun assertParticipant(userId: UUID, conversation: Conversation) {
        val teacherUserId = conversation.teacher.user.id
        val studentUserId = conversation.student.user.id
        if (userId != teacherUserId && userId != studentUserId) {
            throw ForbiddenException("You are not a participant in this conversation")
        }
    }

    private fun toConversationDto(conversation: Conversation, callerUserId: UUID): ConversationDto {
        val unread = messageRepository.countByConversationIdAndIsReadFalseAndSenderIdNot(
            conversation.id!!, callerUserId
        )
        return ConversationDto(
            id            = conversation.id!!,
            teacherId     = conversation.teacher.id!!,
            teacherName   = conversation.teacher.user.fullName,
            studentId     = conversation.student.id!!,
            studentName   = conversation.student.user.fullName,
            lastMessageAt = conversation.lastMessageAt,
            unreadCount   = unread,
            createdAt     = conversation.createdAt
        )
    }
}
