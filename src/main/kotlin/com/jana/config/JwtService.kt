package com.jana.config

import io.jsonwebtoken.Claims
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Service
import java.time.Instant
import java.util.Date
import java.util.UUID
import javax.crypto.SecretKey

@Service
@EnableConfigurationProperties(JwtProperties::class)
class JwtService(private val props: JwtProperties) {

    // Built eagerly so a weak or missing secret fails at startup, not on the first login.
    private val key: SecretKey = run {
        val bytes = props.secret.toByteArray(Charsets.UTF_8)
        require(bytes.size >= MIN_SECRET_BYTES) {
            "JWT_SECRET (jana.jwt.secret) is ${bytes.size * 8} bits; HMAC-SHA256 requires at least " +
                "${MIN_SECRET_BYTES * 8} bits ($MIN_SECRET_BYTES+ characters). " +
                "Set a longer JWT_SECRET, e.g. generate one with: openssl rand -base64 64"
        }
        Keys.hmacShaKeyFor(bytes)
    }

    private companion object {
        const val MIN_SECRET_BYTES = 32
    }

    fun generateAccessToken(userId: UUID, role: String): String {
        val now = Instant.now()
        return Jwts.builder()
            .subject(userId.toString())
            .claim("role", role)
            .claim("type", "access")
            .issuedAt(Date.from(now))
            .expiration(Date.from(now.plusSeconds(props.accessTokenTtlMinutes * 60)))
            .signWith(key)
            .compact()
    }

    fun generateRefreshToken(userId: UUID): String {
        val now = Instant.now()
        return Jwts.builder()
            .subject(userId.toString())
            .claim("type", "refresh")
            .issuedAt(Date.from(now))
            .expiration(Date.from(now.plusSeconds(props.refreshTokenTtlDays * 24 * 60 * 60)))
            .signWith(key)
            .compact()
    }

    fun parseClaims(token: String): Claims =
        Jwts.parser().verifyWith(key).build().parseSignedClaims(token).payload

    fun extractUserId(token: String): UUID =
        UUID.fromString(parseClaims(token).subject)

    fun isValid(token: String): Boolean = try {
        parseClaims(token)
        true
    } catch (ex: Exception) {
        false
    }
}
