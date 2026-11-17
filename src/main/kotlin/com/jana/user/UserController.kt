package com.jana.user

import com.jana.auth.UserRepository
import com.jana.common.NotFoundException
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/users")
@Tag(name = "Users")
class UserController(
    private val deviceTokenRepository: DeviceTokenRepository,
    private val userRepository: UserRepository
) {

    @Operation(summary = "Register or reactivate a device token for push notifications")
    @PostMapping("/device-token")
    fun registerDeviceToken(
        auth: Authentication,
        @Valid @RequestBody request: RegisterDeviceRequest
    ): ResponseEntity<Void> {
        val user = userRepository.findById(auth.userId())
            .orElseThrow { NotFoundException("User not found") }

        val existing = deviceTokenRepository.findByToken(request.token)
        if (existing.isPresent) {
            val dt = existing.get()
            dt.user     = user
            dt.isActive = true
            deviceTokenRepository.save(dt)
        } else {
            deviceTokenRepository.save(
                DeviceToken(user = user, token = request.token, platform = request.platform)
            )
        }

        return ResponseEntity.ok().build()
    }

    @Operation(summary = "Deactivate a device token")
    @DeleteMapping("/device-token")
    fun deactivateDeviceToken(
        @RequestParam token: String
    ): ResponseEntity<Void> {
        deviceTokenRepository.findByToken(token).ifPresent {
            it.isActive = false
            deviceTokenRepository.save(it)
        }
        return ResponseEntity.noContent().build()
    }
}
