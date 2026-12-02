package br.com.salgados.dto.response;

import br.com.salgados.domain.enums.Unit;
import br.com.salgados.domain.model.ProductionItem;

import java.math.BigDecimal;

/** Item de produção lido do snapshot (quantidades em unidade-base). */
public record ProductionItemResponse(
        Long ingredientId,
        String ingredient,
        Unit baseUnit,
        BigDecimal plannedQuantity,
        BigDecimal actualQuantity,
        BigDecimal unitCost,
        BigDecimal totalCost) {

    public static ProductionItemResponse from(ProductionItem i) {
        return new ProductionItemResponse(
                i.ingredientId(),
                i.ingredientNameSnapshot(),
                i.baseUnitSnapshot(),
                i.plannedQuantity(),
                i.actualQuantity(),
                i.unitCostSnapshot(),
                i.totalCostSnapshot());
    }
}
