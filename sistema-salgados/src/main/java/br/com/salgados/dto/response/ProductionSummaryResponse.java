package br.com.salgados.dto.response;

import br.com.salgados.domain.enums.ProductionStatus;
import br.com.salgados.domain.model.Production;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Linha da lista do histórico (somente snapshot). */
public record ProductionSummaryResponse(
        Long id,
        LocalDate productionDate,
        String product,
        int recipeVersion,
        BigDecimal requestedQuantity,
        BigDecimal producedQuantity,
        BigDecimal totalCost,
        BigDecimal unitCost,
        ProductionStatus status) {

    public static ProductionSummaryResponse from(Production p) {
        return new ProductionSummaryResponse(
                p.id(),
                p.productionDate(),
                p.productNameSnapshot(),
                p.recipeVersion(),
                p.requestedQuantity(),
                p.producedQuantity(),
                p.totalCost(),
                p.unitCost(),
                p.status());
    }
}
