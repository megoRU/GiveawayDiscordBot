package main.core.events;

import lombok.AllArgsConstructor;
import main.jsonparser.JSONParsers;
import main.model.entity.ActiveGiveaways;
import main.model.entity.Scheduling;
import main.model.repository.ActiveGiveawayRepository;
import main.model.repository.SchedulingRepository;
import main.service.GiveawayRepositoryService;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@AllArgsConstructor
public class CancelCommand {

    private final ActiveGiveawayRepository activeGiveawayRepository;
    private final GiveawayRepositoryService giveawayRepositoryService;
    private final SchedulingRepository schedulingRepository;
    private static final JSONParsers jsonParsers = new JSONParsers();

    @Transactional
    public void cancel(@NotNull SlashCommandInteractionEvent event) {
        if (event.getGuild() == null) return;
        long guildId = event.getGuild().getIdLong();
        String giveawayId = event.getOption("giveaway-id", OptionMapping::getAsString);

        event.deferReply().setEphemeral(true).queue();

        if (giveawayId != null) {
            if (giveawayId.matches("[0-9]+")) {
                long giveawayIdLong = Long.parseLong(giveawayId);
                ActiveGiveaways activeGiveaways = activeGiveawayRepository.findByMessageId(giveawayIdLong);

                if (activeGiveaways == null || !activeGiveaways.getGuildId().equals(guildId)) {
                    String giveawayNotFound = jsonParsers.getLocale("giveaway_not_found", guildId);
                    event.getHook().sendMessage(giveawayNotFound).setEphemeral(true).queue();
                } else {
                    removeActiveGiveaway(event, activeGiveaways);
                }
            } else {
                Scheduling scheduling = schedulingRepository.findByIdSalt(giveawayId);

                if (scheduling == null || !scheduling.getGuildId().equals(guildId)) {
                    String selectMenuSchedulingNotFound = jsonParsers.getLocale("select_menu_scheduling_not_found", guildId);
                    event.getHook().sendMessage(selectMenuSchedulingNotFound).setEphemeral(true).queue();
                } else {
                    removeScheduling(scheduling);

                    String cancelSchedulingGiveaway = jsonParsers.getLocale("cancel_scheduling_giveaway", guildId);
                    event.getHook().sendMessage(cancelSchedulingGiveaway).setEphemeral(true).queue();
                }
            }
        } else {
            List<ActiveGiveaways> giveawayList = activeGiveawayRepository.findByGuildId(guildId);
            List<Scheduling> schedulingList = schedulingRepository.findByGuildId(guildId);

            if (giveawayList != null && giveawayList.size() > 1) {
                String moreGiveawayForCancel = jsonParsers.getLocale("more_giveaway_for_cancel", guildId);
                event.getHook().sendMessage(moreGiveawayForCancel).setEphemeral(true).queue();
            } else if (schedulingList.size() > 1) {
                String moreSchedulingForCancel = jsonParsers.getLocale("more_scheduling_for_cancel", guildId);
                event.getHook().sendMessage(moreSchedulingForCancel).setEphemeral(true).queue();
            } else {
                if (giveawayList != null && giveawayList.size() == 1) {
                    removeActiveGiveaway(event, giveawayList.getFirst());
                } else if (schedulingList.size() == 1) {
                    Scheduling scheduling = schedulingList.getFirst();
                    String cancelSchedulingGiveaway = jsonParsers.getLocale("cancel_scheduling_giveaway", guildId);

                    removeScheduling(scheduling);
                    event.getHook().sendMessage(cancelSchedulingGiveaway).setEphemeral(true).queue();
                } else {
                    String giveawayNotFound = jsonParsers.getLocale("giveaway_not_found", guildId);
                    event.getHook().sendMessage(giveawayNotFound).setEphemeral(true).queue();
                }
            }
        }
    }

    private void removeScheduling(@NotNull Scheduling scheduling) {
        String idSalt = scheduling.getIdSalt();
        schedulingRepository.deleteByIdSalt(idSalt);
    }

    private void removeActiveGiveaway(SlashCommandInteractionEvent event, ActiveGiveaways giveaway) {
        boolean canceled = giveawayRepositoryService.deleteBeforeWinnersAreSelected(giveaway.getMessageId());
        String key = canceled ? "cancel_giveaway" : "giveaway_cancel_unavailable";
        event.getHook().sendMessage(jsonParsers.getLocale(key, giveaway.getGuildId())).setEphemeral(true).queue();
    }
}
