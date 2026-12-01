package br.com.salgados.dto.request;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

/**
 * marginPercent não leva anotação de faixa de propósito: a regra (0 <= m < 100) é do
 * CostCalculationService e devolve o código INVALID_MARGIN (T-09).
 */
public record ProductionSimulationRequest(
        @NotNull(message = "Informe a receita.")
        Long recipeId,

        @NotNull(message = "Informe a quantidade desejada.")
        @DecimalMin(value = "0", inclusive = false, message = "A quantidade desejada deve ser maior que zero.")
        @Digits(integer = 9, fraction = 4, message = "Quantidade desejada inválida.")
        BigDecimal desiredQuantity,

        @DecimalMin(value = "0", message = "Os custos adicionais não podem ser negativos.")
        @Digits(integer = 10, fraction = 2, message = "Os custos adicionais aceitam no máximo 2 casas decimais.")
        BigDecimal additionalCosts,

        Boolean includeSuggestedPrice,

        BigDecimal marginPercent) {
}