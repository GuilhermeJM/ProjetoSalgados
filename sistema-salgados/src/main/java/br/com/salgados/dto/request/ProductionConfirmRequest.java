package br.com.salgados.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Confirmação de produção. O servidor recalcula o planejado e os custos;
 * o cliente nunca envia custos. {@code items} é opcional: só os ingredientes
 * cujo consumo real difere do planejado.
 * {@code producedQuantity} é validada no service (INVALID_PRODUCED_QUANTITY).
 */
public record ProductionConfirmRequest(
        @NotNull(message = "Informe a receita.")
        Long recipeId,

        @NotNull(message = "Informe a quantidade solicitada.")
        @Positive(message = "A quantidade solicitada deve ser maior que zero.")
        @Digits(integer = 10, fraction = 4, message = "Use no máximo 4 casas decimais.")
        BigDecimal requestedQuantity,

        @Digits(integer = 10, fraction = 4, message = "Use no máximo 4 casas decimais.")
        BigDecimal producedQuantity,

        LocalDate productionDate,

        @Positive(message = "O peso medido deve ser maior que zero.")
        @Digits(integer = 10, fraction = 4, message = "Use no máximo 4 casas decimais.")
        BigDecimal measuredWeight,

        @PositiveOrZero(message = "Os custos adicionais não podem ser negativos.")
        @Digits(integer = 10, fraction = 2, message = "Use no máximo 2 casas decimais.")
        BigDecimal additionalCosts,

        @Valid
        List<ProductionConfirmItemRequest> items) {
}
