package com.bhahi.hr.service.imple.communication;

import com.bhahi.hr.service.inter.communication.IMailService;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.lang.Nullable;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import tools.jackson.databind.json.JsonMapper;

import java.io.File;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class MailService implements IMailService {

    private static final Logger logger = LoggerFactory.getLogger(MailService.class);

    private final JavaMailSender mailSender;
    private final JsonMapper jsonMapper;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Value("${spring.mail.username}")
    private String from;

    // "smtp" (Gmail, needs port 587) or "brevo" (HTTPS API, works where SMTP ports are blocked, e.g. Render free).
    @Value("${mail.provider:smtp}")
    private String provider;

    @Value("${brevo.api-key:}")
    private String brevoApiKey;

    // ============================================================================
    // Sends an email to a specified recipient with optional HTML content and
    // attachment. The "from" address comes from the existing mail configuration
    // (spring.mail.username) while senderName is used as the display name.
    // Includes validation for attachment path and file existence before adding.
    // Logs success and failure for tracking.
    // ============================================================================
    @Override
    public boolean sendEmail(
            String senderName,
            String recipient,
            String subject,
            String htmlContent,
            boolean hasAttachment,
            @Nullable
            String attachmentPath
    ) {
        if ("brevo".equalsIgnoreCase(provider)) {
            return sendViaBrevo(senderName, recipient, subject, htmlContent, hasAttachment, attachmentPath);
        }
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper messageHelper = new MimeMessageHelper(message, hasAttachment, "UTF-8");

            messageHelper.setFrom(from, senderName);
            messageHelper.setTo(recipient);
            messageHelper.setSubject(subject);
            messageHelper.setText(htmlContent, true);

            if (hasAttachment && attachmentPath != null) {

                File attachmentFile = new File(attachmentPath);
                if (attachmentFile.exists() && attachmentFile.isFile()) {
                    FileSystemResource file = new FileSystemResource(attachmentFile);
                    String fileName = file.getFilename();
                    if (fileName != null && !fileName.isEmpty()) {

                        messageHelper.addAttachment(fileName, file);
                    }
                    logger.debug("Attachment added: {}", attachmentFile.getName());
                } else {
                    logger.warn("Attachment file not found or is not a valid file: {}", attachmentPath);
                }
            }

            mailSender.send(message);
            logger.info("Email successfully sent to {} with subject: {}", recipient, subject);
            return true;

        } catch (MessagingException | UnsupportedEncodingException e) {
            logger.error("Failed to send email to {} with subject: {}", recipient, subject, e);
            return false;
        }
    }

    // ============================================================================
    // Sends through Brevo's HTTPS API (port 443). Used instead of SMTP on hosts that
    // block SMTP ports. "from" must be a sender you verified inside Brevo.
    // ============================================================================
    private boolean sendViaBrevo(String senderName, String recipient, String subject,
                                 String htmlContent, boolean hasAttachment, String attachmentPath) {
        if (brevoApiKey == null || brevoApiKey.isBlank()) {
            logger.error("mail.provider=brevo but BREVO_API_KEY is not set, email to {} not sent", recipient);
            return false;
        }
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("sender", Map.of("name", senderName, "email", from));
            body.put("to", List.of(Map.of("email", recipient)));
            body.put("subject", subject);
            body.put("htmlContent", htmlContent);

            if (hasAttachment && attachmentPath != null && !attachmentPath.isBlank()) {
                File file = new File(attachmentPath);
                if (file.exists() && file.isFile()) {
                    List<Map<String, String>> attachments = new ArrayList<>();
                    attachments.add(Map.of(
                            "name", file.getName(),
                            "content", Base64.getEncoder().encodeToString(Files.readAllBytes(file.toPath()))));
                    body.put("attachment", attachments);
                } else {
                    logger.warn("Attachment file not found or is not a valid file: {}", attachmentPath);
                }
            }

            HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.brevo.com/v3/smtp/email"))
                    .timeout(Duration.ofSeconds(20))
                    .header("api-key", brevoApiKey)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonMapper.writeValueAsString(body)))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 == 2) {
                logger.info("Email successfully sent via Brevo to {} with subject: {}", recipient, subject);
                return true;
            }
            logger.error("Brevo rejected the email to {} (HTTP {}): {}", recipient, response.statusCode(), response.body());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logger.error("Interrupted while sending email to {} via Brevo", recipient, e);
            return false;
        } catch (Exception e) {
            logger.error("Failed to send email to {} via Brevo", recipient, e);
            return false;
        }
    }
}