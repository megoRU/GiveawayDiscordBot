package main.giveaway;

import api.megoru.ru.entity.Winners;
import api.megoru.ru.impl.MegoruAPI;
import lombok.AllArgsConstructor;
import main.config.BotStart;
import main.controller.UpdateController;
import main.jsonparser.JSONParsers;
import main.model.entity.ActiveGiveaways;
import main.service.GiveawayRepositoryService;
import main.service.ParticipantsGrabber;
import main.service.ParticipantsGrabber.GiveawayRoleUnavailableException;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.exceptions.ErrorResponseException;
import net.dv8tion.jda.api.requests.ErrorResponse;
import net.dv8tion.jda.api.requests.RestAction;
import net.dv8tion.jda.api.requests.restaction.MessageCreateAction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Color;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@AllArgsConstructor
public class GiveawayEnds {

    private static final Logger LOGGER = LoggerFactory.getLogger(GiveawayEnds.class.getName());
    private static final JSONParsers jsonParsers = new JSONParsers();

    private final MegoruAPI api = new MegoruAPI.Builder().build();
    private final GiveawayRepositoryService giveawayRepositoryService;

    public boolean cancel(ActiveGiveaways giveaway, UpdateController updateController) {
        return Boolean.TRUE.equals(giveawayRepositoryService.withLockedGiveaway(giveaway.getMessageId(),
                current -> current.getWinnerIds() == null && cancel(current, updateController, "giveaway_was_canceled")));
    }

    private boolean cancel(ActiveGiveaways giveaway, UpdateController updateController, String reason) {
        long guildId = giveaway.getGuildId();
        EmbedBuilder embed = new EmbedBuilder()
                .setColor(GiveawayUtils.getUserColor(guildId))
                .setTitle(jsonParsers.getLocale(reason, guildId))
                .setDescription(jsonParsers.getLocale("gift_giveaway_deleted", guildId));

        try {
            send(updateController.setViewRest(embed.build(), guildId, giveaway.getChannelId(), giveaway.getMessageId()));
        } catch (Exception e) {
            if (!isPermanentDiscordError(e)) {
                LOGGER.warn("Не удалось отправить сообщение об отмене розыгрыша {}", giveaway.getMessageId(), e);
                return false;
            }
        }
        giveawayRepositoryService.deleteGiveaway(giveaway.getMessageId());
        return true;
    }

    public void stop(ActiveGiveaways giveaway, int countWinner, UpdateController updateController) {
        long messageId = giveaway.getMessageId();
        try {
            // Commit the result before publishing it. A retry or another worker uses the same winners.
            boolean ready = Boolean.TRUE.equals(giveawayRepositoryService.withLockedGiveaway(messageId, current -> {
                if (current.getWinnerIds() == null) {
                    prepareWinners(current, countWinner, updateController);
                }
                return current.getWinnerIds() != null;
            }));
            if (!ready) return;

            giveawayRepositoryService.withLockedGiveaway(messageId, current -> {
                if (current.getWinnerIds() != null) {
                    publishWinners(current, updateController);
                }
                return null;
            });
        } catch (RuntimeException e) {
            LOGGER.warn("Не удалось завершить розыгрыш {}", messageId, e);
        }
    }

    private void prepareWinners(ActiveGiveaways giveaway, int countWinner, UpdateController updateController) {
        long messageId = giveaway.getMessageId();
        Set<Participant> participantSet;
        try {
            if (giveaway.isPredefined()) {
                participantSet = giveawayRepositoryService.findAllParticipants(messageId).stream()
                        .map(participant -> new Participant(participant.getUserId(), participant.getNickName()))
                        .collect(Collectors.toSet());
            } else {
                participantSet = new ParticipantsGrabber(giveawayRepositoryService).get(giveaway);
            }
        } catch (GiveawayRoleUnavailableException e) {
            cancel(giveaway, updateController, "giveaway_required_role_unavailable");
            return;
        } catch (Exception e) {
            LOGGER.warn("Не удалось получить участников розыгрыша {}", messageId, e);
            return;
        }

        List<Long> participants = participantSet.stream().map(Participant::userId).distinct().toList();
        if (participants.isEmpty()) {
            cancel(giveaway, updateController, "giveaway_was_canceled");
            return;
        }
        if (countWinner > participants.size() || participants.size() < Objects.requireNonNullElse(giveaway.getMinParticipants(), 1)) {
            cancel(giveaway, updateController, "gift_not_enough_users");
            return;
        }

        List<Long> winners;
        try {
            winners = participants.size() == 1
                    ? participants
                    : api.getWinners(new Winners(countWinner, 0, participants.size() - 1)).stream()
                            .map(index -> participants.get(Integer.parseInt(index)))
                            .distinct()
                            .toList();
            if (winners.size() != countWinner) {
                throw new IllegalStateException("Winner service returned an unexpected number of distinct winners");
            }
        } catch (Exception e) {
            reportWinnerServiceError(giveaway, updateController);
            LOGGER.warn("Не удалось выбрать победителей розыгрыша {}", messageId, e);
            return;
        }

        new GiveawayUserHandler(giveawayRepositoryService).saveUser(giveaway, participantSet.stream().toList());
        giveaway.setWinnerIds(winners.stream().map(String::valueOf).collect(Collectors.joining(",")));
    }

    private void reportWinnerServiceError(ActiveGiveaways giveaway, UpdateController updateController) {
        if (giveaway.isFinish()) return;

        giveaway.setFinish(true);
        long guildId = giveaway.getGuildId();
        EmbedBuilder errors = new EmbedBuilder()
                .setColor(Color.RED)
                .setTitle(jsonParsers.getLocale("errors_with_api", guildId))
                .setDescription(jsonParsers.getLocale("errors_descriptions", guildId));
        updateController.setView(errors.build(), guildId, giveaway.getChannelId(),
                List.of(Button.link("https://discord.gg/MhEzJNDf", "Support")));
    }

    private void publishWinners(ActiveGiveaways giveaway, UpdateController updateController) {
        long guildId = giveaway.getGuildId();
        long channelId = giveaway.getChannelId();
        long messageId = giveaway.getMessageId();
        String[] winners = giveaway.getWinnerIds().split(",");
        String mentions = Arrays.stream(winners).map(id -> "<@" + id + ">").collect(Collectors.joining(", "));
        String url = GiveawayUtils.getDiscordUrlMessage(guildId, channelId, messageId);
        String giftUrl = String.format(jsonParsers.getLocale("gift_url", guildId), url);
        String guildText = GiveawayUtils.getGuildText(guildId);
        String announcement = guildText == null
                ? String.format(jsonParsers.getLocale(winners.length == 1 ? "gift_congratulations" : "gift_congratulations_many", guildId),
                        mentions, giftUrl)
                : guildText.replace("@winner", mentions).replace("@link", giftUrl);

        try {
            EmbedBuilder embed = GiveawayEmbedUtils.giveawayEnd(mentions, winners.length, giveaway);
            if (send(updateController.setViewRest(embed.build(), guildId, channelId, messageId))) {
                MessageCreateAction action = updateController.setViewRest(BotStart.getJda(), announcement, guildId, channelId);
                if (action != null) {
                    send(action.setNonce("win-" + messageId));
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Не удалось опубликовать победителей розыгрыша {}", messageId, e);
            if (!isPermanentDiscordError(e)) return;
        }

        giveawayRepositoryService.backupAllParticipants(messageId);
        giveawayRepositoryService.deleteGiveaway(messageId);
    }

    private boolean send(RestAction<Message> action) {
        if (action == null) return false;
        action.timeout(20, TimeUnit.SECONDS).complete();
        return true;
    }

    private boolean isPermanentDiscordError(Throwable throwable) {
        if (throwable instanceof ErrorResponseException ex) {
            ErrorResponse error = ex.getErrorResponse();
            return error == ErrorResponse.UNKNOWN_MESSAGE
                    || error == ErrorResponse.MISSING_ACCESS
                    || error == ErrorResponse.MISSING_PERMISSIONS
                    || error == ErrorResponse.UNKNOWN_CHANNEL
                    || error == ErrorResponse.UNKNOWN_GUILD;
        }
        return false;
    }
}
