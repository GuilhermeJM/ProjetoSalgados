package br.com.salgados.dto.request;

import br.com.salgados.domain.enums.Unit;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;

/** Consumo real de um ingrediente que difere do planejado. */
public record ProductionConfirmItemRequest(
        @NotNull(message = "Informe o ingrediente.")
        Long ingredientId,

        @NotNull(message = "Informe o consumo real.")
        @PositiveOrZero(message = "O consumo real não pode ser negativo.")
        @Digits(integer = 12, fraction = 4, message = "Use no máximo 4 casas decimais.")
        BigDecimal actualQuantity,

        @NotNull(message = "Informe a unidade.")
        Unit unit) {
}
