package com.jana.common

import org.springframework.http.HttpStatus

open class ApiException(
    val status: HttpStatus,
    override val message: String,
    val code: String = status.name
) : RuntimeException(message)

class NotFoundException(message: String) :
    ApiException(HttpStatus.NOT_FOUND, message, "NOT_FOUND")

class BadRequestException(message: String) :
    ApiException(HttpStatus.BAD_REQUEST, message, "BAD_REQUEST")

class UnauthorizedException(message: String = "Invalid credentials") :
    ApiException(HttpStatus.UNAUTHORIZED, message, "UNAUTHORIZED")

class ConflictException(message: String) :
    ApiException(HttpStatus.CONFLICT, message, "CONFLICT")

/** Thrown when an authenticated user tries to access a resource they don't own. */
class ForbiddenException(message: String = "You do not have permission to access this resource") :
    ApiException(HttpStatus.FORBIDDEN, message, "FORBIDDEN")

class ServiceUnavailableException(message: String = "Service temporarily unavailable") :
    ApiException(HttpStatus.SERVICE_UNAVAILABLE, message, "SERVICE_UNAVAILABLE")

data class ApiErrorResponse(
    val code: String,
    val message: String,
    val timestamp: Long = System.currentTimeMillis()
)
