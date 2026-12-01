package br.com.salgados.domain.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import br.com.salgados.exception.BusinessException;

class CostCalculationServiceTest {

    private final CostCalculationService service = new CostCalculationService();

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static void assertValor(String esperado, BigDecimal real) {
        assertEquals(0, new BigDecimal(esperado).compareTo(real), "esperado " + esperado + " mas foi " + real);
    }

    @Test
    void custoUnitarioDeDezQuilosPorCinquentaReais() {
        // T-01: 10 kg (10000 g) por R$ 50 -> R$ 0,005/g = R$ 5/kg
        assertValor("0.005", service.unitCost(bd("50"), bd("10000")));
    }

    @Test
    void primeiraCompraUsaOCustoDaPropriaCompra() {
        assertValor("0.005", service.newAverageCost(bd("0"), bd("0"), bd("10000"), bd("50")));
    }

    @Test
    void t02_segundaCompraGeraCustoMedioPonderado() {
        // saldo 10 kg a R$ 5/kg; compra 5 kg por R$ 30 -> 15 kg a R$ 5,333333/kg
        BigDecimal media = service.newAverageCost(bd("10000"), bd("0.005"), bd("5000"), bd("30"));

        assertValor("0.0053333333", media);
        assertValor("5.3333333", media.multiply(bd("1000")));
    }

    @Test
    void saldoZeradoIgnoraOCustoAntigo() {
        // sobrou custo médio de uma compra anterior, mas o saldo acabou
        assertValor("0.006", service.newAverageCost(bd("0"), bd("9.99"), bd("1000"), bd("6")));
    }

    @Test
    void arredondaMeioParaCimaComDezCasas() {
        assertValor("0.6666666667", service.unitCost(bd("2"), bd("3")));
        assertValor("3.3333333333", service.unitCost(bd("10"), bd("3")));
    }

    @Test
    void mediasSucessivasNaoAcumulamErroDeArredondamento() {
        // 3 compras de 1 kg: R$ 3,33 + R$ 3,34 + R$ 3,33 = R$ 10,00 por 3000 g
        BigDecimal m1 = service.newAverageCost(bd("0"), bd("0"), bd("1000"), bd("3.33"));
        BigDecimal m2 = service.newAverageCost(bd("1000"), m1, bd("1000"), bd("3.34"));
        BigDecimal m3 = service.newAverageCost(bd("2000"), m2, bd("1000"), bd("3.33"));

        assertValor("0.0033333333", m3);   // = 10 / 3000, arredondado
    }

    @Test
    void rejeitaQuantidadeZero() {
        assertThrows(IllegalArgumentException.class, () -> service.unitCost(bd("10"), bd("0")));
    }

    @Test
    void valorDoEstoqueArredondaParaCentavos() {
        assertValor("50", service.stockValue(bd("10000"), bd("0.005")));
        assertValor("80", service.stockValue(bd("15000"), bd("0.0053333333")));   // 79,9999995
        assertValor("0.01", service.stockValue(bd("3"), bd("0.0033333333")));     // 0,0099999999
    }
        // ===== M4: escala, custo unitário de produção e preço sugerido =====

    private static void valor(String esperado, BigDecimal real) {
        assertEquals(0, new BigDecimal(esperado).compareTo(real),
                "esperado " + esperado + " mas veio " + real);
    }

    @Test
    void fatorDeEscala_rende100_desejado250_da2ponto5() {
        var costs = new CostCalculationService();
        valor("2.5", costs.scaleFactor(new BigDecimal("250"), new BigDecimal("100")));
    }

    @Test
    void quantidadeEscalada_multiplicaAntesDeDividir() {
        var costs = new CostCalculationService();
        // 1 un para render 100, desejado 33 -> 0,33 (mantém a fração)
        valor("0.33", costs.scaledQuantity(new BigDecimal("1"), new BigDecimal("33"), new BigDecimal("100")));
        // 1000 g para 100, desejado 250 -> 2500 g
        valor("2500", costs.scaledQuantity(new BigDecimal("1000"), new BigDecimal("250"), new BigDecimal("100")));
    }

    @Test
    void custoUnitarioDeProducao_quatroCasas() {
        var costs = new CostCalculationService();
        valor("0.3600", costs.productionUnitCost(new BigDecimal("72.00"), new BigDecimal("200")));
        valor("0.3333", costs.productionUnitCost(new BigDecimal("100.00"), new BigDecimal("300")));
    }

    @Test
    void precoSugerido_custo080_margem30_arredondaParaCima_115() {
        var costs = new CostCalculationService();
        valor("1.15", costs.suggestedPrice(new BigDecimal("0.80"), new BigDecimal("30")));
    }

    @Test
    void precoSugerido_nuncaArredondaParaBaixo() {
        var costs = new CostCalculationService();
        // 1,00 / 0,7 = 1,428571... -> 1,43 (arredondamento comum daria 1,43; aqui o ponto é: 1,2 / 0,7 = 1,7142 -> 1,72)
        valor("1.72", costs.suggestedPrice(new BigDecimal("1.20"), new BigDecimal("30")));
        // 1,141 sem margem -> 1,15
        valor("1.15", costs.suggestedPrice(new BigDecimal("1.141"), BigDecimal.ZERO));
    }

    @Test
    void precoSugerido_margemZero_devolveOCustoNoCentavoSuperior() {
        var costs = new CostCalculationService();
        valor("0.80", costs.suggestedPrice(new BigDecimal("0.80"), BigDecimal.ZERO));
    }

    @Test
    void precoSugerido_margem100ouNegativa_rejeitada() {
        var costs = new CostCalculationService();
        var e1 = assertThrows(BusinessException.class,
                () -> costs.suggestedPrice(new BigDecimal("0.80"), new BigDecimal("100")));
        assertEquals("INVALID_MARGIN", e1.getCode());
        var e2 = assertThrows(BusinessException.class,
                () -> costs.suggestedPrice(new BigDecimal("0.80"), new BigDecimal("-1")));
        assertEquals("INVALID_MARGIN", e2.getCode());
    }
}