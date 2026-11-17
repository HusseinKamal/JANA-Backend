package com.jana.common

import com.jana.config.MailProperties
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.mail.javamail.MimeMessageHelper

interface EmailService {
    fun sendOtp(toEmail: String, toName: String?, otp: String, subject: String, bodyHtml: String)
}

/**
 * Real SMTP implementation. Used when spring.mail.host is set to a non-empty value.
 */
class SmtpEmailService(
    private val mailSender: JavaMailSender,
    private val mailProperties: MailProperties
) : EmailService {

    private val log = LoggerFactory.getLogger(SmtpEmailService::class.java)

    override fun sendOtp(toEmail: String, toName: String?, otp: String, subject: String, bodyHtml: String) {
        try {
            val msg = mailSender.createMimeMessage()
            val helper = MimeMessageHelper(msg, true, "UTF-8")
            helper.setFrom("${mailProperties.fromName} <${mailProperties.fromAddress}>")
            helper.setTo(toEmail)
            helper.setSubject(subject)
            helper.setText(bodyHtml, true)
            mailSender.send(msg)
            log.info("Email sent to $toEmail | subject: $subject")
        } catch (ex: Exception) {
            log.error("Failed to send email to $toEmail: ${ex.message}", ex)
        }
    }
}

/**
 * No-op fallback. Logs OTPs to console so local dev works without an SMTP server.
 */
class NoOpEmailService : EmailService {
    private val log = LoggerFactory.getLogger(NoOpEmailService::class.java)

    override fun sendOtp(toEmail: String, toName: String?, otp: String, subject: String, bodyHtml: String) {
        log.warn("📧 [NO-OP EMAIL] To: $toEmail | Subject: $subject | OTP: $otp")
    }
}

@Configuration
@EnableConfigurationProperties(MailProperties::class)
class EmailServiceConfig {

    /**
     * Register the real SMTP service only when spring.mail.host is set and non-empty.
     */
    @Bean
    @ConditionalOnExpression("!'\${spring.mail.host:}'.trim().isEmpty()")
    fun smtpEmailService(mailSender: JavaMailSender, mailProperties: MailProperties): EmailService =
        SmtpEmailService(mailSender, mailProperties)

    /**
     * Register the no-op fallback only when no other EmailService bean exists.
     * This naturally loses out to smtpEmailService when mail.host is configured.
     */
    @Bean
    @ConditionalOnMissingBean(EmailService::class)
    fun noOpEmailService(): EmailService = NoOpEmailService()
}
