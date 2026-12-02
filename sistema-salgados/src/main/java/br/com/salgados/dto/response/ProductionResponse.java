package br.com.salgados.dto.response;

import br.com.salgados.domain.enums.ProductionStatus;
import br.com.salgados.domain.model.Production;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Detalhe de uma produção: somente dados congelados (snapshot). */
public record ProductionResponse(
        Long id,
        Long productId,
        Long recipeId,
        int recipeVersion,
        String product,
        BigDecimal recipeYield,
        BigDecimal scaleFactor,
        BigDecimal requestedQuantity,
        BigDecimal producedQuantity,
        BigDecimal measuredWeight,
        ProductionStatus status,
        LocalDate productionDate,
        BigDecimal directCost,
        BigDecimal additionalCosts,
        BigDecimal totalCost,
        BigDecimal unitCost,
        LocalDateTime createdAt,
        List<ProductionItemResponse> items,
        List<Long> movementIds) {

    public static ProductionResponse from(Production p, List<ProductionItemResponse> items,
                                          List<Long> movementIds) {
        return new ProductionResponse(
                p.id(),
                p.productId(),
                p.recipeId(),
                p.recipeVersion(),
                p.productNameSnapshot(),
                p.recipeYieldSnapshot(),
                p.scaleFactor(),
                p.requestedQuantity(),
                p.producedQuantity(),
                p.measuredWeight(),
                p.status(),
                p.productionDate(),
                p.directCost(),
                p.additionalCosts(),
                p.totalCost(),
                p.unitCost(),
                p.createdAt(),
                items,
                movementIds);
    }
}
