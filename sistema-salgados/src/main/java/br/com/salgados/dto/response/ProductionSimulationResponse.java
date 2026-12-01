package br.com.salgados.dto.response;

import java.math.BigDecimal;
import java.util.List;

import br.com.salgados.domain.enums.RecipeStatus;

public record ProductionSimulationResponse(
        Long recipeId,
        Long productId,
        String product,
        int recipeVersion,
        RecipeStatus recipeStatus,
        BigDecimal recipeYield,
        BigDecimal desiredQuantity,
        BigDecimal scaleFactor,
        BigDecimal estimatedWeight,
        List<SimulationItemResponse> ingredients,
        BigDecimal directCost,
        BigDecimal additionalCosts,
        BigDecimal estimatedTotalCost,
        BigDecimal estimatedUnitCost,
        BigDecimal marginPercent,
        BigDecimal suggestedUnitPrice,
        boolean stockSufficient,
        List<Warning> warnings) {

    /** Aviso não bloqueante da simulação. */
    public record Warning(String code, String message) {
    }
}