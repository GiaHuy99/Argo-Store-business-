package com.agrostore.notification.api.dto;

/**
 * What the settings screen shows about the channel itself. Deliberately carries no token
 * and no chat id: the bot token is a bearer credential and lives only in the environment.
 *
 * @param telegramConfigured true when the switch is on and both credentials are present
 * @param enabledRules       how many rules are currently armed
 */
public record NotificationStatusResponse(boolean telegramConfigured, long enabledRules,
                                         long totalRules) {
}
