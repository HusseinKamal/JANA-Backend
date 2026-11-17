package com.jana.user

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern

data class RegisterDeviceRequest(
    @field:NotBlank val token: String,
    @field:NotBlank @field:Pattern(regexp = "ANDROID|IOS|WEB", message = "platform must be ANDROID, IOS, or WEB")
    val platform: String
)
