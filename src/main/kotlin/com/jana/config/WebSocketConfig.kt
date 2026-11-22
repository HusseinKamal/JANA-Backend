package com.jana.config

import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Configuration
import org.springframework.messaging.Message
import org.springframework.messaging.MessageChannel
import org.springframework.messaging.simp.config.ChannelRegistration
import org.springframework.messaging.simp.config.MessageBrokerRegistry
import org.springframework.messaging.simp.stomp.StompCommand
import org.springframework.messaging.simp.stomp.StompHeaderAccessor
import org.springframework.messaging.support.ChannelInterceptor
import org.springframework.messaging.support.MessageHeaderAccessor
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker
import org.springframework.web.socket.config.annotation.StompEndpointRegistry
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer

@Configuration
@EnableWebSocketMessageBroker
class WebSocketConfig(
    private val jwtService: JwtService
) : WebSocketMessageBrokerConfigurer {

    private val log = LoggerFactory.getLogger(WebSocketConfig::class.java)

    override fun registerStompEndpoints(registry: StompEndpointRegistry) {
        // /ws is the WebSocket endpoint; SockJS allows fallback for clients without WS support
        // TODO: restrict allowed origins in production
        registry.addEndpoint("/ws")
            .setAllowedOriginPatterns("*")
            .withSockJS()
    }

    override fun configureMessageBroker(registry: MessageBrokerRegistry) {
        // In-memory broker handles /topic (broadcast) and /queue (user-specific) destinations
        registry.enableSimpleBroker("/topic", "/queue")
        // Prefix for messages handled by @MessageMapping methods
        registry.setApplicationDestinationPrefixes("/app")
    }

    override fun configureClientInboundChannel(registration: ChannelRegistration) {
        registration.interceptors(object : ChannelInterceptor {
            override fun preSend(message: Message<*>, channel: MessageChannel): Message<*>? {
                val accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor::class.java)
                if (accessor != null && StompCommand.CONNECT == accessor.command) {
                    // Try Authorization header first, then token query param
                    val authHeader = accessor.getFirstNativeHeader("Authorization")
                    val token = when {
                        authHeader != null && authHeader.startsWith("Bearer ") ->
                            authHeader.substring(7)
                        else ->
                            accessor.getFirstNativeHeader("token")
                    }
                    if (token != null) {
                        try {
                            val claims = jwtService.parseClaims(token)
                            if (claims["type"] == "access") {
                                val userId = claims.subject
                                val role   = claims["role"] as? String ?: "STUDENT"
                                accessor.user = UsernamePasswordAuthenticationToken(
                                    userId, null, listOf(SimpleGrantedAuthority("ROLE_$role"))
                                )
                            }
                        } catch (e: Exception) {
                            log.warn("WebSocket CONNECT: JWT validation failed: ${e.message}")
                        }
                    }
                }
                return message
            }
        })
    }
}
