package br.com.salgados.domain.service;

import br.com.salgados.config.AppProperties;
import br.com.salgados.dto.request.SettingsRequest;
import br.com.salgados.dto.response.SettingsResponse;
import br.com.salgados.exception.BusinessException;
import br.com.salgados.repository.AppSettingRepository;
import br.com.salgados.util.Decimals;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/**
 * Configurações do sistema ({@code app_setting}). Arredondamento do preço e unidades NÃO são
 * configuráveis no M6 (regra fixa: preço sugerido arredondado para cima ao centavo).
 */
@Service
public class SettingsService {

    public static final String KEY_TARGET_MARGIN = "target_margin_percent";
    public static final String KEY_AUTO_ON_EXIT = "backup_auto_on_exit";
    public static final String KEY_KEEP_DAILY = "backup_keep_daily";
    public static final String KEY_KEEP_WEEKLY = "backup_keep_weekly";
    public static final String KEY_EXTRA_DIR = "backup_extra_dir";

    public static final BigDecimal DEFAULT_MARGIN = new BigDecimal("30");
    public static final int DEFAULT_KEEP_DAILY = 7;
    public static final int DEFAULT_KEEP_WEEKLY = 4;

    private final AppSettingRepository settings;
    private final CostCalculationService costs;
    private final AppProperties properties;

    public SettingsService(AppSettingRepository settings, CostCalculationService costs, AppProperties properties) {
        this.settings = settings;
        this.costs = costs;
        this.properties = properties;
    }

    public SettingsResponse get() {
        return new SettingsResponse(
                settings.find(KEY_TARGET_MARGIN).map(String::trim).filter(v -> !v.isEmpty())
                        .map(Decimals::fromDb).orElse(DEFAULT_MARGIN),
                settings.find(KEY_AUTO_ON_EXIT).map(v -> !"false".equalsIgnoreCase(v.trim())).orElse(true),
                intValue(KEY_KEEP_DAILY, DEFAULT_KEEP_DAILY),
                intValue(KEY_KEEP_WEEKLY, DEFAULT_KEEP_WEEKLY),
                settings.find(KEY_EXTRA_DIR).map(String::trim).orElse(""),
                properties.getBackupDir().toString());
    }

    @Transactional
    public SettingsResponse update(SettingsRequest request) {
        if (request.targetMarginPercent() == null) {
            throw invalid("Informe a margem-alvo.");
        }
        costs.validateMargin(request.targetMarginPercent()); // INVALID_MARGIN
        if (request.backupAutoOnExit() == null) {
            throw invalid("Informe se o backup automático ao encerrar fica ligado.");
        }
        if (request.backupKeepDaily() == null || request.backupKeepDaily() < 1) {
            throw invalid("Backups diários a manter: informe um inteiro maior ou igual a 1.");
        }
        if (request.backupKeepWeekly() == null || request.backupKeepWeekly() < 0) {
            throw invalid("Backups semanais a manter: informe um inteiro maior ou igual a 0.");
        }
        String extraDir = request.backupExtraDir() == null ? "" : request.backupExtraDir().trim();
        validateExtraDir(extraDir);

        settings.upsert(KEY_TARGET_MARGIN, Decimals.toDb(request.targetMarginPercent()));
        settings.upsert(KEY_AUTO_ON_EXIT, Boolean.toString(request.backupAutoOnExit()));
        settings.upsert(KEY_KEEP_DAILY, Integer.toString(request.backupKeepDaily()));
        settings.upsert(KEY_KEEP_WEEKLY, Integer.toString(request.backupKeepWeekly()));
        settings.upsert(KEY_EXTRA_DIR, extraDir);
        return get();
    }

    private void validateExtraDir(String extraDir) {
        if (extraDir.isEmpty()) {
            return;
        }
        try {
            Path dir = Path.of(extraDir);
            if (!Files.isDirectory(dir) || !Files.isWritable(dir)) {
                throw invalid("Pasta de cópia extra: a pasta \"" + extraDir
                        + "\" não existe ou não pode ser gravada. Conecte o dispositivo e confira o caminho.");
            }
        } catch (InvalidPathException e) {
            throw invalid("Pasta de cópia extra: caminho inválido.");
        }
    }

    private int intValue(String key, int fallback) {
        return settings.find(key).map(v -> {
            try {
                return Integer.parseInt(v.trim());
            } catch (NumberFormatException e) {
                return fallback;
            }
        }).orElse(fallback);
    }

    private static BusinessException invalid(String message) {
        return new BusinessException("INVALID_SETTING", message);
    }
}
