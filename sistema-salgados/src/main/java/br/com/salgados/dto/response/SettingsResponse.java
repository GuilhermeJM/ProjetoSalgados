package br.com.salgados.dto.response;

import java.math.BigDecimal;

/** {@code backupDir} é somente informativo (a pasta onde os backups ficam; não é alterável pela API). */
public record SettingsResponse(
        BigDecimal targetMarginPercent,
        boolean backupAutoOnExit,
        int backupKeepDaily,
        int backupKeepWeekly,
        String backupExtraDir,
        String backupDir) {
}
