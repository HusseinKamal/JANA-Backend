package com.jana.notification

import com.jana.auth.User
import com.jana.auth.UserRepository
import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import com.jana.user.DeviceToken
import com.jana.user.DeviceTokenRepository
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.Optional
import java.util.UUID

class NotificationServiceTest {

    private lateinit var notificationRepository: NotificationRepository
    private lateinit var userRepository: UserRepository
    private lateinit var deviceTokenRepository: DeviceTokenRepository
    private lateinit var fcmService: FcmService

    private lateinit var notificationService: NotificationService

    private val userId = UUID.randomUUID()

    @BeforeEach
    fun setUp() {
        notificationRepository = mockk()
        userRepository         = mockk()
        deviceTokenRepository  = mockk()
        fcmService             = mockk()

        notificationService = NotificationService(
            notificationRepository = notificationRepository,
            userRepository         = userRepository,
            deviceTokenRepository  = deviceTokenRepository,
            fcmService             = fcmService
        )
    }

    // ── 1: createInternal persists notification ───────────────────────────────

    @Test
    fun createInternal_persistsNotification() {
        val user = mockk<User>().also { every { it.id } returns userId }

        every { userRepository.findById(userId) } returns Optional.of(user)
        every { deviceTokenRepository.findAllByUserIdAndIsActiveTrue(userId) } returns emptyList()
        every { notificationRepository.save(any()) } answers { firstArg() }

        notificationService.createInternal(userId = userId, type = "TYPE", title = "Title")

        verify { notificationRepository.save(match { it.type == "TYPE" && it.title == "Title" }) }
        verify(exactly = 0) { fcmService.sendToTokens(any(), any(), any(), any()) }
    }

    // ── 2: createInternal fans out FCM to active tokens ───────────────────────

    @Test
    fun createInternal_fanOutFcm_toActiveTokens() {
        val user = mockk<User>().also { every { it.id } returns userId }

        val token1 = mockk<DeviceToken>().also { every { it.token } returns "tok1" }
        val token2 = mockk<DeviceToken>().also { every { it.token } returns "tok2" }

        every { userRepository.findById(userId) } returns Optional.of(user)
        every { deviceTokenRepository.findAllByUserIdAndIsActiveTrue(userId) } returns listOf(token1, token2)
        every { notificationRepository.save(any()) } answers { firstArg() }
        every { fcmService.sendToTokens(any(), any(), any(), any()) } just runs

        notificationService.createInternal(
            userId      = userId,
            type        = "TYPE",
            title       = "Title",
            actionType  = "ACT",
            actionValue = "val"
        )

        verify {
            fcmService.sendToTokens(
                listOf("tok1", "tok2"),
                "Title",
                null,
                match { it["type"] == "TYPE" && it["actionType"] == "ACT" && it["actionValue"] == "val" }
            )
        }
    }

    // ── 3: createInternal silently returns when user not found ────────────────

    @Test
    fun createInternal_userNotFound_silentlyReturns() {
        every { userRepository.findById(any()) } returns Optional.empty()

        notificationService.createInternal(UUID.randomUUID(), "T", "T")

        verify(exactly = 0) { notificationRepository.save(any()) }
    }

    // ── 4: markRead wrong user throws ForbiddenException ─────────────────────

    @Test
    fun markRead_wrongUser_throwsForbidden() {
        val notifId          = UUID.randomUUID()
        val ownerUserId      = UUID.randomUUID()
        val requestingUserId = UUID.randomUUID()

        val ownerUser    = mockk<User>().also { every { it.id } returns ownerUserId }
        val notification = mockk<Notification>().also {
            every { it.user } returns ownerUser
        }

        every { notificationRepository.findById(notifId) } returns Optional.of(notification)

        assertThrows<ForbiddenException> {
            notificationService.markRead(notifId, requestingUserId)
        }
    }

    // ── 5: markAllRead succeeds ───────────────────────────────────────────────

    @Test
    fun markAllRead_success() {
        every { notificationRepository.markAllReadForUser(userId) } just runs

        notificationService.markAllRead(userId)

        verify { notificationRepository.markAllReadForUser(userId) }
    }

    // ── 6: delete succeeds ────────────────────────────────────────────────────

    @Test
    fun delete_success() {
        val notifId = UUID.randomUUID()
        val owner   = mockk<User>().also { every { it.id } returns userId }
        val notification = mockk<Notification>().also {
            every { it.user } returns owner
        }

        every { notificationRepository.findById(notifId) } returns Optional.of(notification)
        every { notificationRepository.delete(any()) } just runs

        notificationService.delete(notifId, userId)

        verify { notificationRepository.delete(any()) }
    }
}
