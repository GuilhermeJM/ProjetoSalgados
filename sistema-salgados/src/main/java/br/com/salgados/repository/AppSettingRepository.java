package br.com.salgados.repository;

import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AppSettingRepository {

    private final JdbcTemplate jdbc;

    public AppSettingRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Valor bruto (texto) de uma configuração, se existir. */
    public Optional<String> find(String key) {
        return jdbc.query(
                "SELECT value FROM app_setting WHERE \"key\" = ?",
                (rs, i) -> rs.getString(1),
                key).stream().findFirst();
    }
}