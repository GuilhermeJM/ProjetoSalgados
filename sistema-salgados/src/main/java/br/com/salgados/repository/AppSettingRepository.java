package br.com.salgados.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

@Repository
public class AppSettingRepository {

    private final JdbcTemplate jdbc;

    public AppSettingRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<String> find(String key) {
        return jdbc.query("SELECT value FROM app_setting WHERE key = ?",
                (rs, i) -> rs.getString(1), key).stream().findFirst();
    }

    public Map<String, String> findAll() {
        Map<String, String> all = new LinkedHashMap<>();
        jdbc.query("SELECT key, value FROM app_setting ORDER BY key",
                rs -> {
                    all.put(rs.getString(1), rs.getString(2));
                });
        return all;
    }

    /** Insere ou atualiza (SQLite &ge; 3.24). */
    public void upsert(String key, String value) {
        jdbc.update("INSERT INTO app_setting (key, value) VALUES (?, ?) "
                + "ON CONFLICT(key) DO UPDATE SET value = excluded.value", key, value);
    }
}