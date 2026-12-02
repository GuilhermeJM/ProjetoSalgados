package br.com.salgados.domain.model;

import br.com.salgados.domain.enums.ProductionStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Produção confirmada (espelha a tabela {@code production}).
 * Os campos "snapshot" congelam o que valia na data da produção.
 */
public record Production(
        Long id,
        Long productId,
        Long recipeId,
        int recipeVersion,
        String productNameSnapshot,
        BigDecimal recipeYieldSnapshot,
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
        LocalDateTime createdAt) {
}
