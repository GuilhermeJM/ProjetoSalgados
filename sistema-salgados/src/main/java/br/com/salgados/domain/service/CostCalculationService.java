package br.com.salgados.domain.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

import org.springframework.stereotype.Service;

import br.com.salgados.exception.BusinessException;

@Service
public class CostCalculationService {

    /** Casas decimais do custo por unidade-base (R$ por g, ml ou un). */
    public static final int COST_SCALE = 10;
    public static final RoundingMode COST_ROUNDING = RoundingMode.HALF_UP;

    /** Custo por unidade-base de uma compra: valor total pago / quantidade comprada. */
    public BigDecimal unitCost(BigDecimal totalCost, BigDecimal quantityBase) {
        if (quantityBase.signum() <= 0) {
            throw new IllegalArgumentException("A quantidade deve ser maior que zero.");
        }
        return totalCost.divide(quantityBase, COST_SCALE, COST_ROUNDING);
    }

    /**
     * Custo médio ponderado depois de uma compra:
     * (saldo anterior x custo médio anterior + valor pago) / (saldo anterior + quantidade comprada).
     * Usa o valor pago diretamente, e não quantidade x custo unitário arredondado,
     * para que o erro de arredondamento não se acumule entre compras.
     * Se não havia saldo, vale o custo unitário da nova compra.
     */
    public BigDecimal newAverageCost(BigDecimal previousStock, BigDecimal previousAverageCost,
                                     BigDecimal purchasedQuantity, BigDecimal purchaseTotalCost) {
        if (previousStock.signum() <= 0) {
            return unitCost(purchaseTotalCost, purchasedQuantity);
        }
        BigDecimal totalValue = previousStock.multiply(previousAverageCost).add(purchaseTotalCost);
        BigDecimal totalQuantity = previousStock.add(purchasedQuantity);
        return totalValue.divide(totalQuantity, COST_SCALE, COST_ROUNDING);
    }

    /** Valor do estoque em reais (quantidade x custo médio), arredondado para centavos. */
    public BigDecimal stockValue(BigDecimal quantityBase, BigDecimal unitCost) {
        return quantityBase.multiply(unitCost).setScale(2, RoundingMode.HALF_UP);
    }

        // ===== M4: simulação de produção (matemática pura) =====

    /** Preço de venda: casas e arredondamento centralizados aqui (decisão: sempre para cima ao centavo). */
    public static final int PRICE_SCALE = 2;
    public static final RoundingMode PRICE_ROUNDING = RoundingMode.UP;
    /** Custo unitário de produção exibido/gravado com 4 casas. */
    public static final int UNIT_COST_SCALE = 4;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** quantidade desejada / rendimento da receita. */
    public BigDecimal scaleFactor(BigDecimal desiredQuantity, BigDecimal yieldQuantity) {
        return desiredQuantity.divide(yieldQuantity, COST_SCALE, RoundingMode.HALF_UP);
    }

    /** Multiplica primeiro e divide por último, para reduzir erro de arredondamento. */
    public BigDecimal scaledQuantity(BigDecimal itemQuantityBase, BigDecimal desiredQuantity, BigDecimal yieldQuantity) {
        return itemQuantityBase.multiply(desiredQuantity)
                .divide(yieldQuantity, COST_SCALE, RoundingMode.HALF_UP);
    }

    /** Custo total / quantidade, com 4 casas. */
    public BigDecimal productionUnitCost(BigDecimal totalCost, BigDecimal quantity) {
        return totalCost.divide(quantity, UNIT_COST_SCALE, RoundingMode.HALF_UP);
    }

    /** Margem sobre o preço de venda: aceita 0 <= margem < 100. */
    public void validateMargin(BigDecimal marginPercent) {
        if (marginPercent == null || marginPercent.signum() < 0 || marginPercent.compareTo(HUNDRED) >= 0) {
            throw new BusinessException("INVALID_MARGIN",
                    "A margem deve ser maior ou igual a 0% e menor que 100%.");
        }
    }

    /** preço = custo unitário / (1 − margem/100), arredondado para cima ao centavo. */
    public BigDecimal suggestedPrice(BigDecimal unitCost, BigDecimal marginPercent) {
        validateMargin(marginPercent);
        BigDecimal divisor = BigDecimal.ONE.subtract(
                marginPercent.divide(HUNDRED, COST_SCALE, RoundingMode.HALF_UP));
        return unitCost.divide(divisor, COST_SCALE, RoundingMode.HALF_UP)
                .setScale(PRICE_SCALE, PRICE_ROUNDING);
    }

}