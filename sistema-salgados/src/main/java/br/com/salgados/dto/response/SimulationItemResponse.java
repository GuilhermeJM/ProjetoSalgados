package br.com.salgados.dto.response;

import java.math.BigDecimal;

import br.com.salgados.domain.enums.Unit;

/** Quantidades em unidade-base (baseUnit), como o resto da API. */
public record SimulationItemResponse(
        Long ingredientId,
        String ingredient,
        Unit baseUnit,
        BigDecimal requiredQuantity,
        BigDecimal availableQuantity,
        BigDecimal shortfall,
        BigDecimal unitCost,
        BigDecimal estimatedCost,
        boolean sufficient,
        boolean active) {
}