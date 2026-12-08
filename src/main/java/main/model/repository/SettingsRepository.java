package main.model.repository;

import main.model.entity.Settings;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public interface SettingsRepository extends JpaRepository<Settings, Long> {

    @Transactional
    @Modifying
    void deleteByServerId(Long serverId);

    @Transactional
    @Modifying
    @Query(value = """
            INSERT INTO settings (server_id, language) VALUES (:guildId, :language)
            ON DUPLICATE KEY UPDATE language = VALUES(language)
            """, nativeQuery = true)
    void upsertLanguage(@Param("guildId") long guildId, @Param("language") String language);
}
