package com.dayclose.notification.service;

import com.twilio.Twilio;
import com.twilio.rest.api.v2010.account.Message;
import com.twilio.type.PhoneNumber;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;

/**
 * SMS provider using Twilio.
 * Mock delivery is the default until explicitly enabled.
 */
@Component
public class SmsProvider {

    private static final Logger log = LoggerFactory.getLogger(SmsProvider.class);

    @Value("${dayclose.sms.twilio.account-sid:}")
    private String twilioAccountSid;

    @Value("${dayclose.sms.twilio.auth-token:}")
    private String twilioAuthToken;

    @Value("${dayclose.sms.twilio.from-number:}")
    private String twilioFromNumber;

    @Value("${dayclose.sms.twilio.whatsapp-from:}")
    private String twilioWhatsAppFrom;

    @Value("${dayclose.sms.enabled:false}")
    private boolean enabled;

    private boolean twilioConfigured = false;

    @PostConstruct
    public void init() {
        if (!enabled) {
            log.info("SMS provider running in mock mode");
            return;
        }
        if (twilioAccountSid.isBlank() || twilioAuthToken.isBlank() || twilioFromNumber.isBlank()) {
            throw new IllegalStateException("Twilio credentials and sender required when SMS is enabled");
        }
        Twilio.init(twilioAccountSid, twilioAuthToken);
        twilioConfigured = true;
    }

    /**
     * Send an SMS message via Twilio.
     * Mock delivery is used only when Twilio is disabled.
     */
    public boolean send(String recipient, String message) {
        if (!twilioConfigured) {
            log.info("Mock delivery accepted");
            return true;
        }

        try {
            // Normalize phone number (Twilio requires E.164 format)
            String normalizedRecipient = normalizePhoneNumber(recipient);

            Message twilioMessage = Message.creator(
                    new PhoneNumber(normalizedRecipient),
                    new PhoneNumber(twilioFromNumber),
                    message
            ).create();

            log.info("SMS provider status {}", twilioMessage.getStatus());

            return true;

        } catch (Exception e) {
            log.warn("Provider error {}", e.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * Send a WhatsApp message via Twilio.
     * Mock delivery is used only when Twilio is disabled.
     */
    public boolean sendWhatsApp(String recipient, String message) {
        if (!twilioConfigured) {
            log.info("Mock delivery accepted");
            return true;
        }

        try {
            // WhatsApp requires 'whatsapp:' prefix
            String normalizedRecipient = normalizePhoneNumber(recipient);
            String whatsappRecipient = "whatsapp:" + normalizedRecipient;

            Message twilioMessage = Message.creator(
                    new PhoneNumber(whatsappRecipient),
                    new PhoneNumber(twilioWhatsAppFrom),
                    message
            ).create();

            log.info("WhatsApp provider status {}", twilioMessage.getStatus());

            return true;

        } catch (Exception e) {
            log.warn("Provider error {}", e.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * Normalize phone number to E.164 format.
     * Assumes Indian numbers (+91) if no country code provided.
     */
    private String normalizePhoneNumber(String phone) {
        if (phone != null && phone.matches("[0-9]{10}")) return "+91" + phone;
        if (phone != null && phone.matches("\\+[1-9][0-9]{7,14}")) return phone;
        throw new IllegalArgumentException("Expected an E.164 or ten-digit Indian number");
    }

    /**
     * Check if SMS provider is ready to send real messages.
     */
    public boolean isConfigured() {
        return twilioConfigured;
    }
}
