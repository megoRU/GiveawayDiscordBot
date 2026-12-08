package main.core.events;

import main.config.BotStart;
import main.jsonparser.JSONParsers;
import main.model.repository.SettingsRepository;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class ButtonChangeLanguage {

    private final SettingsRepository settingsRepository;

    public static final String CHANGE_LANGUAGE = "CHANGE_LANGUAGE";
    private static final JSONParsers jsonParsers = new JSONParsers();
    private static final String FLAG_RUS = "\uD83C\uDDF7\uD83C\uDDFA"; //🇷🇺

    @Autowired
    public ButtonChangeLanguage(SettingsRepository settingsRepository) {
        this.settingsRepository = settingsRepository;
    }

    public void change(@NotNull ButtonInteractionEvent event) {
        if (event.getGuild() == null) return;
        long guildId = event.getGuild().getIdLong();

        if (event.getMember() == null || !event.getMember().hasPermission(Permission.MANAGE_SERVER)) {
            event.reply(jsonParsers.getLocale("user_dont_has_permission", guildId)).setEphemeral(true).queue();
            return;
        }

        event.deferEdit().queue();
        if (event.getButton().getEmoji() != null) {
            String buttonName = event.getButton().getEmoji().getName().contains(FLAG_RUS) ? "rus" : "eng";
            event.editButton(event.getButton().asDisabled()).queue();

            settingsRepository.upsertLanguage(guildId, buttonName);
            settingsRepository.findById(guildId).ifPresent(settings -> BotStart.getMapLanguages().put(guildId, settings));
            String buttonLanguage = String.format(jsonParsers.getLocale("button_language", guildId), buttonName);

            event.getHook().sendMessage(buttonLanguage).setEphemeral(true).queue();
        }
    }
}
