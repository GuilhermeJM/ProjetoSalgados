package br.com.salgados.domain.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import br.com.salgados.domain.enums.RecipeStatus;
import br.com.salgados.domain.enums.Unit;
import br.com.salgados.dto.request.IngredientRequest;
import br.com.salgados.dto.request.ProductRequest;
import br.com.salgados.dto.request.ProductionSimulationRequest;
import br.com.salgados.dto.request.PurchaseItemRequest;
import br.com.salgados.dto.request.PurchaseRequest;
import br.com.salgados.dto.request.RecipeItemRequest;
import br.com.salgados.dto.request.RecipeRequest;
import br.com.salgados.dto.response.ProductionSimulationResponse;
import br.com.salgados.dto.response.SimulationItemResponse;
import br.com.salgados.exception.BusinessException;
import br.com.salgados.exception.NotFoundException;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ProductionCalculatorServiceIntegrationTest {

    @Autowired ProductionCalculatorService calculator;
    @Autowired IngredientService ingredientService;
    @Autowired ProductService productService;
    @Autowired RecipeService recipeService;
    @Autowired PurchaseService purchaseService;
    @Autowired JdbcTemplate jdbc;

    // ---------------------------------------------------------------- T-03

    @Test
    void t03_rende100_simula250_fator2ponto5_eIngredientesVezes2ponto5() {
        long farinha = ingrediente("Farinha T03", Unit.G, false);
        long ovo = ingrediente("Ovo T03", Unit.UN, false);
        long produto = produto("Coxinha T03", null);
        // receita digitada em kg; o ingrediente está em G (conversão)
        long receita = receita(produto, "100",
                new RecipeItemRequest(farinha, new BigDecimal("1"), Unit.KG),
                new RecipeItemRequest(ovo, new BigDecimal("4"), Unit.UN));

        var r = simular(receita, "250", null, false, null);

        assertValor("2.5", r.scaleFactor());
        assertValor("100", r.recipeYield());
        assertValor("250", r.desiredQuantity());
        assertValor("2500", item(r, farinha).requiredQuantity()); // 1 kg = 1000 g × 2,5
        assertValor("10", item(r, ovo).requiredQuantity());       // 4 × 2,5
        assertEquals(Unit.G, item(r, farinha).baseUnit());
    }

    // ---------------------------------------------------------------- T-04

    @Test
    void t04_estoqueInsuficiente_marcaFaltaENaoAlteraNada() {
        long farinha = ingrediente("Farinha T04", Unit.G, false);
        comprar(farinha, "1", Unit.KG, "5.00"); // saldo 1000 g
        long produto = produto("Pao T04", null);
        long receita = receita(produto, "100", new RecipeItemRequest(farinha, new BigDecimal("2"), Unit.KG));

        String saldoAntes = saldoGuardado(farinha);
        long movAntes = contar("stock_movement");
        long prodAntes = contar("production");
        long prodItemAntes = contar("production_item");

        var r = simular(receita, "100", null, false, null);

        var linha = item(r, farinha);
        assertValor("2000", linha.requiredQuantity());
        assertValor("1000", linha.availableQuantity());
        assertValor("1000", linha.shortfall());
        assertFalse(linha.sufficient());
        assertFalse(r.stockSufficient());

        assertEquals(saldoAntes, saldoGuardado(farinha));
        assertEquals(movAntes, contar("stock_movement"));
        assertEquals(prodAntes, contar("production"));
        assertEquals(prodItemAntes, contar("production_item"));
    }

    @Test
    void estoqueSuficiente_naoTemFalta() {
        long farinha = ingrediente("Farinha Suf", Unit.G, false);
        comprar(farinha, "10", Unit.KG, "50.00");
        long receita = receita(produto("Pao Suf", null), "100",
                new RecipeItemRequest(farinha, new BigDecimal("1"), Unit.KG));

        var r = simular(receita, "100", null, false, null);

        assertTrue(item(r, farinha).sufficient());
        assertValor("0", item(r, farinha).shortfall());
        assertTrue(r.stockSufficient());
    }

    // ---------------------------------------------------------------- T-09

    @Test
    void t09_margemIgualOuAcimaDe100_ouNegativa_geraInvalidMargin() {
        long farinha = ingrediente("Farinha T09", Unit.G, false);
        long receita = receita(produto("Pao T09", null), "100",
                new RecipeItemRequest(farinha, new BigDecimal("1"), Unit.KG));

        for (String m : List.of("100", "150", "-1")) {
            var e = assertThrows(BusinessException.class,
                    () -> simular(receita, "100", null, true, new BigDecimal(m)));
            assertEquals("INVALID_MARGIN", e.getCode());
        }
    }

    // ---------------------------------------------------------------- custo médio ponderado

    @Test
    void custo_usaCustoMedioPonderado_apos2Compras_ePrecoSugerido() {
        long farinha = ingrediente("Farinha CM", Unit.G, false);
        comprar(farinha, "10", Unit.KG, "50.00"); // T-01
        comprar(farinha, "5", Unit.KG, "30.00");  // T-02 -> custo médio 80/15000 g
        long receita = receita(produto("Pao CM", null), "100",
                new RecipeItemRequest(farinha, new BigDecimal("3"), Unit.KG));

        var r = simular(receita, "100", null, true, null); // margem vem do app_setting (30)

        // 3000 g × 0,0053333333 = 15,9999999 -> R$ 16,00
        assertValor("16.00", item(r, farinha).estimatedCost());
        assertValor("16.00", r.directCost());
        assertValor("0", r.additionalCosts());
        assertValor("16.00", r.estimatedTotalCost());
        assertValor("0.16", r.estimatedUnitCost());
        assertValor("30", r.marginPercent());
        assertValor("0.23", r.suggestedUnitPrice()); // 0,16 / 0,7 = 0,2285 -> 0,23
    }

    // ---------------------------------------------------------------- peso, custos adicionais, margem

    @Test
    void pesoEstimado_comEsemUnitWeight() {
        long farinha = ingrediente("Farinha Peso", Unit.G, false);
        long comPeso = receita(produto("Coxinha Peso", new BigDecimal("80")), "100",
                new RecipeItemRequest(farinha, new BigDecimal("1"), Unit.KG));
        long semPeso = receita(produto("Pao Peso", null), "100",
                new RecipeItemRequest(farinha, new BigDecimal("1"), Unit.KG));

        assertValor("16000", simular(comPeso, "200", null, false, null).estimatedWeight()); // 200 × 80 g
        assertNull(simular(semPeso, "200", null, false, null).estimatedWeight());
    }

    @Test
    void custosAdicionais_somamNoTotalENoCustoUnitario() {
        long farinha = ingrediente("Farinha Add", Unit.G, false);
        comprar(farinha, "10", Unit.KG, "50.00"); // 0,005 por g
        long receita = receita(produto("Pao Add", null), "100",
                new RecipeItemRequest(farinha, new BigDecimal("2"), Unit.KG));

        var r = simular(receita, "100", new BigDecimal("10.00"), false, null);

        assertValor("10.00", r.directCost());       // 2000 g × 0,005
        assertValor("10.00", r.additionalCosts());
        assertValor("20.00", r.estimatedTotalCost());
        assertValor("0.2000", r.estimatedUnitCost());
        assertNull(r.suggestedUnitPrice());          // não pediu preço
        assertNull(r.marginPercent());
    }

    @Test
    void margem_vemDoAppSetting_ouDoOverride() {
        long farinha = ingrediente("Farinha Mg", Unit.G, false);
        comprar(farinha, "10", Unit.KG, "50.00");
        long receita = receita(produto("Pao Mg", null), "100",
                new RecipeItemRequest(farinha, new BigDecimal("3.2"), Unit.KG)); // 16,00 -> 0,16 por un

        var padrao = simular(receita, "100", null, true, null);
        assertValor("30", padrao.marginPercent());
        assertValor("0.23", padrao.suggestedUnitPrice());

        var override = simular(receita, "100", null, true, new BigDecimal("50"));
        assertValor("50", override.marginPercent());
        assertValor("0.32", override.suggestedUnitPrice()); // 0,16 / 0,5
    }

    // ---------------------------------------------------------------- erros e avisos

    @Test
    void receitaInexistente_geraRecipeNotFound() {
        var e = assertThrows(NotFoundException.class, () -> simular(999_999L, "10", null, false, null));
        assertEquals("RECIPE_NOT_FOUND", e.getCode());
    }

    @Test
    void receitaArquivada_simulaComAviso() {
        long farinha = ingrediente("Farinha Arq", Unit.G, false);
        long produto = produto("Pao Arq", null);
        long v1 = receita(produto, "100", new RecipeItemRequest(farinha, new BigDecimal("1"), Unit.KG));
        receita(produto, "100", new RecipeItemRequest(farinha, new BigDecimal("2"), Unit.KG)); // arquiva a v1

        var r = simular(v1, "100", null, false, null);

        assertEquals(RecipeStatus.ARCHIVED, r.recipeStatus());
        assertTrue(temAviso(r, "RECIPE_ARCHIVED"));
        assertValor("1000", item(r, farinha).requiredQuantity());
    }

    @Test
    void ingredienteInativo_simulaComAviso() {
        long farinha = ingrediente("Farinha Inat", Unit.G, false);
        long receita = receita(produto("Pao Inat", null), "100",
                new RecipeItemRequest(farinha, new BigDecimal("1"), Unit.KG));
        ingredientService.setActive(farinha, false);

        var r = simular(receita, "100", null, false, null);

        assertTrue(temAviso(r, "INGREDIENT_INACTIVE"));
        assertFalse(item(r, farinha).active());
    }

    @Test
    void produtoInativo_simulaComAviso() {
        long farinha = ingrediente("Farinha PInat", Unit.G, false);
        long produto = produto("Pao PInat", null);
        long receita = receita(produto, "100", new RecipeItemRequest(farinha, new BigDecimal("1"), Unit.KG));
        productService.setActive(produto, false);

        assertTrue(temAviso(simular(receita, "100", null, false, null), "PRODUCT_INACTIVE"));
    }

    @Test
    void ingredienteNuncaComprado_avisaSemCusto() {
        long farinha = ingrediente("Farinha SemCusto", Unit.G, false);
        long receita = receita(produto("Pao SemCusto", null), "100",
                new RecipeItemRequest(farinha, new BigDecimal("1"), Unit.KG));

        var r = simular(receita, "100", null, false, null);

        assertTrue(temAviso(r, "INGREDIENT_WITHOUT_COST"));
        assertValor("0.00", r.directCost());
    }

    @Test
    void unSemFracao_mantemAFracaoEAvisa() {
        long ovo = ingrediente("Ovo Fr", Unit.UN, false);
        long receita = receita(produto("Bolo Fr", null), "100",
                new RecipeItemRequest(ovo, new BigDecimal("1"), Unit.UN));

        var r = simular(receita, "33", null, false, null);

        assertValor("0.33", item(r, ovo).requiredQuantity()); // não arredonda
        assertTrue(temAviso(r, "FRACTIONAL_QUANTITY"));
    }

    // ---------------------------------------------------------------- helpers

    private ProductionSimulationResponse simular(long recipeId, String desired, BigDecimal additional,
                                                 boolean includePrice, BigDecimal margin) {
        return calculator.simulate(new ProductionSimulationRequest(
                recipeId, new BigDecimal(desired), additional, includePrice, margin));
    }

    private static SimulationItemResponse item(ProductionSimulationResponse r, long ingredientId) {
        return r.ingredients().stream()
                .filter(i -> i.ingredientId() == ingredientId)
                .findFirst().orElseThrow();
    }

    private static boolean temAviso(ProductionSimulationResponse r, String code) {
        return r.warnings().stream().anyMatch(w -> w.code().equals(code));
    }

    private static void assertValor(String esperado, BigDecimal real) {
        assertEquals(0, new BigDecimal(esperado).compareTo(real),
                "esperado " + esperado + " mas veio " + real);
    }

    private long contar(String tabela) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + tabela, Long.class);
    }

    private String saldoGuardado(long ingredientId) {
        return jdbc.queryForObject("SELECT current_stock FROM ingredient WHERE id = ?", String.class, ingredientId);
    }

    // Fixtures: seguem os construtores da seção 6.4 do contexto. Se algum tipo divergir, ajustar só aqui.

    private long ingrediente(String nome, Unit unidade, boolean fracao) {
        return ingredientService.create(
                new IngredientRequest(nome, "Teste", unidade, fracao, BigDecimal.ZERO, unidade)).id();
    }

    private long produto(String nome, BigDecimal pesoUnitario) {
        return productService.create(new ProductRequest(nome, "Teste", null, pesoUnitario)).id();
    }

    private long receita(long produtoId, String rendimento, RecipeItemRequest... itens) {
        return recipeService.create(produtoId,
                new RecipeRequest(new BigDecimal(rendimento), List.of(itens))).id();
    }

    private void comprar(long ingredienteId, String qtd, Unit unidade, String total) {
        purchaseService.register(new PurchaseRequest(LocalDate.now(), null,
                List.of(new PurchaseItemRequest(ingredienteId, new BigDecimal(qtd), unidade, new BigDecimal(total)))));
    }
}