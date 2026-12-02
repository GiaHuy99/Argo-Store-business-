package com.agrostore.notification.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Telegram bot credentials, environment-only (like the JWT secret): a bot token is a
 * bearer credential for the whole bot, so it never goes in the database and is never
 * reachable through the API.
 *
 * @param enabled  master switch. False (the default) means every rule is evaluated and
 *                 logged but nothing is sent — what a dev machine and the test JVM want.
 * @param botToken from {@code @BotFather}
 * @param chatId   the group or user to post into; a group id is negative
 * @param timeout  how long one send may take. Short on purpose: the caller is a sale that
 *                 has already been committed, and nothing downstream waits on the message.
 * @param appBaseUrl where this installation is reachable, e.g. {@code https://shop.example.com}.
 *                 Used only to turn an alert into a tappable link to the customer's debt page.
 *                 Blank (the default) leaves the link out entirely — {@code localhost:3000} is
 *                 useless on the phone that receives the message, so a wrong value is worse
 *                 than none.
 */
@ConfigurationProperties(prefix = "agrostore.telegram")
public record TelegramProperties(boolean enabled, String botToken, String chatId,
                                 Duration timeout, String appBaseUrl) {

    public TelegramProperties {
        timeout = timeout == null ? Duration.ofSeconds(5) : timeout;
    }

    /** The customer's debt page, or null when no base URL is configured. */
    public String customerDebtUrl(Long customerId) {
        if (appBaseUrl == null || appBaseUrl.isBlank() || customerId == null) {
            return null;
        }
        String base = appBaseUrl.endsWith("/")
                ? appBaseUrl.substring(0, appBaseUrl.length() - 1)
                : appBaseUrl;
        return base + "/debt/customers/" + customerId;
    }

    /** True only when the switch is on AND both credentials are actually present. */
    public boolean configured() {
        return enabled && botToken != null && !botToken.isBlank()
                && chatId != null && !chatId.isBlank();
    }
}
