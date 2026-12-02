package com.agrostore.notification.service;

import com.agrostore.notification.config.TelegramProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

/**
 * The one place that talks to {@code api.telegram.org}.
 *
 * <p><b>Nothing here may throw.</b> Every caller is a notification path hanging off a sale or
 * a nightly job that has already committed: a Telegram outage must cost the shop a message,
 * never an order. Failures are logged and swallowed, and {@link #send} reports success as a
 * boolean for the callers (the test endpoint) that want to show it.
 */
@Component
public class TelegramNotifier {

    private static final Logger log = LoggerFactory.getLogger(TelegramNotifier.class);

    /** Telegram rejects a sendMessage body over 4096 characters outright. */
    private static final int MAX_LENGTH = 4096;

    private final TelegramProperties properties;
    private final RestClient http;

    public TelegramNotifier(TelegramProperties properties) {
        this.properties = properties;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.timeout());
        factory.setReadTimeout(properties.timeout());
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    /**
     * Posts one HTML-formatted message.
     *
     * @return true when Telegram accepted it; false when it was skipped (not configured) or
     *         the call failed. Never throws.
     */
    public boolean send(String html) {
        if (!properties.configured()) {
            log.debug("telegram_skipped reason=not_configured length={}",
                    html == null ? 0 : html.length());
            return false;
        }
        if (html == null || html.isBlank()) {
            return false;
        }
        String body = truncate(html);
        try {
            http.post()
                    .uri("https://api.telegram.org/bot{token}/sendMessage", properties.botToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "chat_id", properties.chatId(),
                            "text", body,
                            "parse_mode", "HTML",
                            "disable_web_page_preview", true))
                    .retrieve()
                    .toBodilessEntity();
            log.info("telegram_sent length={}", body.length());
            return true;
        } catch (RuntimeException e) {
            // The token is in the URI, so the exception message can carry it: log our own
            // text and the type, never the exception's own message or a stack trace.
            log.warn("telegram_send_failed type={}", e.getClass().getSimpleName());
            return false;
        }
    }

    private static String truncate(String html) {
        if (html.length() <= MAX_LENGTH) {
            return html;
        }
        return html.substring(0, MAX_LENGTH - 20) + "\n… (đã cắt bớt)";
    }

    /** Escapes the three characters Telegram's HTML parse mode treats as markup. */
    public static String escape(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
