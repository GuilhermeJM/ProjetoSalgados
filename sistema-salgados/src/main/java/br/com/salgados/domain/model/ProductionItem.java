package br.com.salgados.domain.model;

import br.com.salgados.domain.enums.Unit;

import java.math.BigDecimal;

/**
 * Item de uma produção (espelha a tabela {@code production_item}).
 * Quantidades na unidade-base; custo unitário = custo médio no momento da confirmação.
 */
public record ProductionItem(
        Long id,
        Long productionId,
        Long ingredientId,
        String ingredientNameSnapshot,
        Unit baseUnitSnapshot,
        BigDecimal plannedQuantity,
        BigDecimal actualQuantity,
        BigDecimal unitCostSnapshot,
        BigDecimal totalCostSnapshot) {
}
