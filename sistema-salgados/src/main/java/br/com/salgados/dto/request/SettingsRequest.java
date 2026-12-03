package br.com.salgados.dto.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Conjunto completo de configurações (o PUT substitui tudo).
 * A faixa da margem (0 &le; x &lt; 100) é validada no service (INVALID_MARGIN).
 */
public record SettingsRequest(
        @NotNull(message = "Informe a margem-alvo.")
        @Digits(integer = 3, fraction = 2, message = "Use no máximo 2 casas decimais.")
        BigDecimal targetMarginPercent,

        @NotNull(message = "Informe se o backup automático ao encerrar fica ligado.")
        Boolean backupAutoOnExit,

        @NotNull(message = "Informe quantos backups diários manter.")
        @Min(value = 1, message = "Mantenha pelo menos 1 backup diário.")
        @Max(value = 365, message = "No máximo 365 backups diários.")
        Integer backupKeepDaily,

        @NotNull(message = "Informe quantos backups semanais manter.")
        @Min(value = 0, message = "O valor não pode ser negativo.")
        @Max(value = 104, message = "No máximo 104 backups semanais.")
        Integer backupKeepWeekly,

        @Size(max = 500, message = "Use no máximo 500 caracteres.")
        String backupExtraDir) {
}
