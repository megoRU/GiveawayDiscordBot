ALTER TABLE `active_giveaways`
    ADD COLUMN IF NOT EXISTS `winner_ids` VARCHAR(600) DEFAULT NULL;

ALTER TABLE `list_users`
    ADD COLUMN IF NOT EXISTS `archived_at` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    ADD INDEX IF NOT EXISTS `list_users_guild_giveaway` (`guild_id`, `giveaway_id`, `created_user_id`),
    ADD INDEX IF NOT EXISTS `list_users_archived_at` (`archived_at`);
