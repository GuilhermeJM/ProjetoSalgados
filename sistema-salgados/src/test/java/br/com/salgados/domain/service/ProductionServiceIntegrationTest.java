package br.com.salgados.domain.service;

import br.com.salgados.domain.enums.ProductionStatus;
import br.com.salgados.domain.enums.SourceType;
import br.com.salgados.domain.enums.Unit;
import br.com.salgados.domain.model.Ingredient;
import br.com.salgados.domain.model.StockMovement;
import br.com.salgados.dto.request.IngredientRequest;
import br.com.salgados.dto.request.ProductRequest;
import br.com.salgados.dto.request.ProductionConfirmItemRequest;
import br.com.salgados.dto.request.ProductionConfirmRequest;
import br.com.salgados.dto.request.PurchaseItemRequest;
import br.com.salgados.dto.request.PurchaseRequest;
import br.com.salgados.dto.request.RecipeItemRequest;
import br.com.salgados.dto.request.RecipeRequest;
import br.com.salgados.dto.response.ProductionItemResponse;
import br.com.salgados.dto.response.ProductionResponse;
import br.com.salgados.dto.response.ProductionSummaryResponse;
import br.com.salgados.exception.BusinessException;
import br.com.salgados.repository.IngredientRepository;
import br.com.salgados.repository.StockMovementRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M5 — confirmação de produção e histórico (T-05, T-07 e casos extras).
 * T-06 (rollback real) fica em {@link ProductionRollbackIntegrationTest}, que não pode ser @Transactional.
 *
 * Cenário padrão: receita de 100 UN = Farinha 1 kg + Ovo 4 un.
 * Compras (5 dias atrás): Farinha 10 kg por R$ 40,00 (R$ 0,004/g); Ovo 30 un por R$ 24,00 (R$ 0,80/un).
 * Produzir 200 UN => planejado: Farinha 2000 g (R$ 8,00) + Ovo 8 un (R$ 6,40) = direto R$ 14,40.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ProductionServiceIntegrationTest {

    @Autowired ProductionService productionService;
    @Autowired IngredientService ingredientService;
    @Autowired ProductService productService;
    @Autowired RecipeService recipeService;
    @Autowired PurchaseService purchaseService;
    @Autowired IngredientRepository ingredientRepository;
    @Autowired StockMovementRepository movementRepository;
    @Autowired StockRecalculationService recalculation;
    @Autowired JdbcTemplate jdbc;

    private final LocalDate hoje = LocalDate.now();

    // ------------------------------------------------------------------ T-05

    @Test
    void confirmaProducaoComEstoqueSuficiente_gravaSnapshotsEMovimentos() {
        Cenario c = montar(hoje.minusDays(5), true);

        ProductionResponse r = productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("200"), bd("196"), null, bd("15800"), bd("5.00"), null));

        assertEquals(ProductionStatus.CONFIRMED, r.status());
        assertEquals(1, r.recipeVersion());
        assertEquals("Coxinha", r.product());
        assertEquals(hoje, r.productionDate());
        assertValor("100", r.recipeYield());
        assertValor("2", r.scaleFactor());
        assertValor("200", r.requestedQuantity());
        assertValor("196", r.producedQuantity());
        assertValor("15800", r.measuredWeight());
        assertValor("14.40", r.directCost());
        assertValor("5.00", r.additionalCosts());
        assertValor("19.40", r.totalCost());
        // custo unitário usa a quantidade PRODUZIDA (196), 4 casas: 19,40 / 196 = 0,0990
        assertValor("0.0990", r.unitCost());

        assertEquals(2, r.items().size());
        ProductionItemResponse farinha = item(r, "Farinha");
        assertValor("2000", farinha.plannedQuantity());
        assertValor("2000", farinha.actualQuantity());
        assertValor("0.004", farinha.unitCost());
        assertValor("8.00", farinha.totalCost());
        ProductionItemResponse ovo = item(r, "Ovo");
        assertValor("8", ovo.plannedQuantity());
        assertValor("0.8", ovo.unitCost());
        assertValor("6.40", ovo.totalCost());

        assertEquals(1, contar("production"));
        assertEquals(2, contar("production_item"));
        List<StockMovement> movs = movementRepository.findBySource(SourceType.PRODUCTION, r.id());
        assertEquals(2, movs.size());
        for (StockMovement m : movs) {
            assertTrue(m.quantity().signum() < 0, "movimento de produção deve ser negativo");
            assertEquals(r.id(), m.sourceId());
        }
        assertEquals(2, r.movementIds().size());

        assertValor("8000", ingredientRepository.findById(c.farinhaId).orElseThrow().currentStock());
        assertValor("22", ingredientRepository.findById(c.ovoId).orElseThrow().currentStock());
        assertSaldoConsistenteComExtrato(c.farinhaId);
        assertSaldoConsistenteComExtrato(c.ovoId);
    }

    @Test
    void semProducaoInformada_usaQuantidadeSolicitadaNoCustoUnitario() {
        Cenario c = montar(hoje.minusDays(5), true);

        ProductionResponse r = productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("200"), null, null, null, null, null));

        assertValor("200", r.producedQuantity());
        assertValor("14.40", r.totalCost());
        assertValor("0.0720", r.unitCost()); // 14,40 / 200
        assertEquals(null, r.measuredWeight());
    }

    // ------------------------------------------------------------------ T-07

    @Test
    void historicoNaoMudaQuandoPrecoDeCompraMudaDepois() {
        Cenario c = montar(hoje.minusDays(5), true);
        ProductionResponse r = productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("200"), bd("196"), null, null, bd("5.00"), null));

        // compra a preço bem diferente: custo médio atual do ingrediente muda
        comprar(c.farinhaId, "10", Unit.KG, "100.00", hoje);
        BigDecimal novoCusto = ingredientRepository.findById(c.farinhaId).orElseThrow().currentAverageCost();
        assertNotEquals(0, novoCusto.compareTo(new BigDecimal("0.004")), "o custo médio deveria ter mudado");

        ProductionResponse detalhe = productionService.findById(r.id());
        assertValor("19.40", detalhe.totalCost());
        assertValor("0.0990", detalhe.unitCost());
        ProductionItemResponse farinha = item(detalhe, "Farinha");
        assertValor("0.004", farinha.unitCost());
        assertValor("8.00", farinha.totalCost());

        ProductionSummaryResponse linha = productionService.list(null, null, null, null, null).get(0);
        assertValor("19.40", linha.totalCost());
        assertValor("0.0990", linha.unitCost());
    }

    @Test
    void historicoGuardaNomeDaEpocaMesmoSeCadastroMudar() {
        Cenario c = montar(hoje.minusDays(5), true);
        ProductionResponse r = productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("100"), null, null, null, null, null));

        jdbc.update("UPDATE ingredient SET name = 'Farinha RENOMEADA' WHERE id = ?", c.farinhaId);
        jdbc.update("UPDATE product SET name = 'Produto RENOMEADO' WHERE id = ?", c.produtoId);

        ProductionResponse detalhe = productionService.findById(r.id());
        assertEquals("Coxinha", detalhe.product());
        assertEquals("Farinha de trigo", item(detalhe, "Farinha").ingredient());
    }

    // ------------------------------------------------------------------ real x planejado

    @Test
    void consumoRealDiferenteDoPlanejado_baixaOReal() {
        Cenario c = montar(hoje.minusDays(5), true);

        ProductionResponse r = productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("200"), null, null, null, null,
                List.of(new ProductionConfirmItemRequest(c.farinhaId, bd("2.1"), Unit.KG))));

        ProductionItemResponse farinha = item(r, "Farinha");
        assertValor("2000", farinha.plannedQuantity());
        assertValor("2100", farinha.actualQuantity());
        assertValor("8.40", farinha.totalCost());
        assertValor("14.80", r.directCost()); // 8,40 + 6,40
        assertValor("7900", ingredientRepository.findById(c.farinhaId).orElseThrow().currentStock());
        assertValor("22", ingredientRepository.findById(c.ovoId).orElseThrow().currentStock());
        assertSaldoConsistenteComExtrato(c.farinhaId);
    }

    @Test
    void consumoRealZero_guardaItemMasNaoGeraMovimento() {
        Cenario c = montar(hoje.minusDays(5), true);

        ProductionResponse r = productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("200"), null, null, null, null,
                List.of(new ProductionConfirmItemRequest(c.ovoId, BigDecimal.ZERO, Unit.UN))));

        assertEquals(2, r.items().size());
        ProductionItemResponse ovo = item(r, "Ovo");
        assertValor("8", ovo.plannedQuantity());
        assertValor("0", ovo.actualQuantity());
        assertValor("0", ovo.totalCost());
        assertEquals(1, movementRepository.findBySource(SourceType.PRODUCTION, r.id()).size());
        assertValor("30", ingredientRepository.findById(c.ovoId).orElseThrow().currentStock());
        assertValor("8000", ingredientRepository.findById(c.farinhaId).orElseThrow().currentStock());
    }

    @Test
    void nenhumIngredienteConsumido_eRecusado() {
        Cenario c = montar(hoje.minusDays(5), true);

        String codigo = codigo(() -> productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("200"), null, null, null, null,
                List.of(new ProductionConfirmItemRequest(c.farinhaId, BigDecimal.ZERO, Unit.G),
                        new ProductionConfirmItemRequest(c.ovoId, BigDecimal.ZERO, Unit.UN)))));

        assertEquals("INVALID_QUANTITY", codigo);
        assertNadaGravado();
    }

    @Test
    void ingredienteForaDaReceita_eRecusado() {
        Cenario c = montar(hoje.minusDays(5), true);
        long salId = ingrediente("Sal", Unit.G, false);

        String codigo = codigo(() -> productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("200"), null, null, null, null,
                List.of(new ProductionConfirmItemRequest(salId, bd("10"), Unit.G)))));

        assertEquals("INGREDIENT_NOT_IN_RECIPE", codigo);
        assertNadaGravado();
    }

    @Test
    void ingredienteRepetidoNoConsumoReal_eRecusado() {
        Cenario c = montar(hoje.minusDays(5), true);

        String codigo = codigo(() -> productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("200"), null, null, null, null,
                List.of(new ProductionConfirmItemRequest(c.farinhaId, bd("2"), Unit.KG),
                        new ProductionConfirmItemRequest(c.farinhaId, bd("3"), Unit.KG)))));

        assertEquals("DUPLICATE_PRODUCTION_ITEM", codigo);
        assertNadaGravado();
    }

    // ------------------------------------------------------------------ UN sem fração

    @Test
    void ingredienteUnSemFracao_planejadoFracionadoExigeRealInteiro() {
        Cenario c = montar(hoje.minusDays(5), true);

        // 33 UN => ovo planejado 4 x 33 / 100 = 1,32 un (fracionado) e o ingrediente não aceita fração
        String semItens = codigo(() -> productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("33"), null, null, null, null, null)));
        assertEquals("INVALID_QUANTITY", semItens);

        String realFracionado = codigo(() -> productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("33"), null, null, null, null,
                List.of(new ProductionConfirmItemRequest(c.ovoId, bd("1.5"), Unit.UN)))));
        assertEquals("INVALID_QUANTITY", realFracionado);
        assertNadaGravado();

        ProductionResponse r = productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("33"), null, null, null, null,
                List.of(new ProductionConfirmItemRequest(c.ovoId, bd("1"), Unit.UN))));
        ProductionItemResponse ovo = item(r, "Ovo");
        assertValor("1.32", ovo.plannedQuantity());
        assertValor("1", ovo.actualQuantity());
        assertValor("29", ingredientRepository.findById(c.ovoId).orElseThrow().currentStock());
        assertValor("330", item(r, "Farinha").plannedQuantity());
    }

    // ------------------------------------------------------------------ bloqueios

    @Test
    void estoqueInsuficiente_naoGravaNada() {
        Cenario c = montar(hoje.minusDays(5), true);

        // 5000 UN => farinha 50 kg, mas só há 10 kg
        String codigo = codigo(() -> productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("5000"), null, null, null, null, null)));

        assertEquals("INSUFFICIENT_STOCK", codigo);
        assertNadaGravado();
        assertValor("10000", ingredientRepository.findById(c.farinhaId).orElseThrow().currentStock());
        assertValor("30", ingredientRepository.findById(c.ovoId).orElseThrow().currentStock());
    }

    @Test
    void dataRetroativaPermitida_gravaMovimentoNaDataInformada() {
        Cenario c = montar(hoje.minusDays(5), true);
        LocalDate data = hoje.minusDays(2);

        ProductionResponse r = productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("100"), null, data, null, null, null));

        assertEquals(data, r.productionDate());
        for (StockMovement m : movementRepository.findBySource(SourceType.PRODUCTION, r.id())) {
            assertEquals(data.atStartOfDay(), m.occurredAt());
        }
        // custo do snapshot = custo médio ATUAL (decisão 1 do M5)
        assertValor("0.004", item(r, "Farinha").unitCost());
        assertSaldoConsistenteComExtrato(c.farinhaId);
    }

    @Test
    void dataRetroativaQueDeixaSaldoNegativoNoHistorico_eRecusada() {
        // estoque só existe a partir de ontem; produção datada de 3 dias atrás ficaria negativa
        Cenario c = montar(hoje.minusDays(1), true);

        String codigo = codigo(() -> productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("100"), null, hoje.minusDays(3), null, null, null)));

        assertEquals("NEGATIVE_STOCK_IN_HISTORY", codigo);
        assertNadaGravado();
    }

    @Test
    void dataFutura_eRecusada() {
        Cenario c = montar(hoje.minusDays(5), true);

        String codigo = codigo(() -> productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("100"), null, hoje.plusDays(1), null, null, null)));

        assertEquals("PRODUCTION_DATE_IN_FUTURE", codigo);
        assertNadaGravado();
    }

    @Test
    void quantidadeProduzidaZeroOuNegativa_eRecusada() {
        Cenario c = montar(hoje.minusDays(5), true);

        String zero = codigo(() -> productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("100"), BigDecimal.ZERO, null, null, null, null)));
        String negativa = codigo(() -> productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("100"), bd("-5"), null, null, null, null)));

        assertEquals("INVALID_PRODUCED_QUANTITY", zero);
        assertEquals("INVALID_PRODUCED_QUANTITY", negativa);
        assertNadaGravado();
    }

    @Test
    void receitaArquivada_eRecusada() {
        Cenario c = montar(hoje.minusDays(5), true);
        // nova versão arquiva a anterior
        receita(c.produtoId, "100", new RecipeItemRequest(c.farinhaId, bd("1"), Unit.KG));

        String codigo = codigo(() -> productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("100"), null, null, null, null, null)));

        assertEquals("RECIPE_NOT_ACTIVE", codigo);
        assertNadaGravado();
    }

    @Test
    void produtoInativo_eRecusado() {
        Cenario c = montar(hoje.minusDays(5), true);
        productService.setActive(c.produtoId, false);

        String codigo = codigo(() -> productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("100"), null, null, null, null, null)));

        assertEquals("PRODUCT_INACTIVE", codigo);
        assertNadaGravado();
    }

    @Test
    void ingredienteInativo_eRecusado() {
        Cenario c = montar(hoje.minusDays(5), true);
        ingredientService.setActive(c.ovoId, false);

        String codigo = codigo(() -> productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("100"), null, null, null, null, null)));

        assertEquals("INGREDIENT_INACTIVE", codigo);
        assertNadaGravado();
    }

    @Test
    void ingredienteSemCustoMedio_eRecusado() {
        Cenario c = montar(hoje.minusDays(5), false); // ovo nunca foi comprado

        String codigo = codigo(() -> productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("100"), null, null, null, null, null)));

        assertEquals("INGREDIENT_WITHOUT_COST", codigo);
        assertNadaGravado();
    }

    @Test
    void receitaInexistente_devolveRecipeNotFound() {
        String codigo = codigo(() -> productionService.confirm(new ProductionConfirmRequest(
                999_999L, bd("100"), null, null, null, null, null)));

        assertEquals("RECIPE_NOT_FOUND", codigo);
    }

    // ------------------------------------------------------------------ histórico

    @Test
    void listaFiltraPorPeriodoProdutoEStatus_maisRecentePrimeiro() {
        Cenario c = montar(hoje.minusDays(10), true);
        long outroProduto = produto("Risole");
        long outraReceita = receita(outroProduto, "50", new RecipeItemRequest(c.farinhaId, bd("500"), Unit.G));

        ProductionResponse antiga = productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("100"), null, hoje.minusDays(4), null, null, null));
        ProductionResponse recente = productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, bd("100"), null, hoje, null, null, null));
        ProductionResponse doOutro = productionService.confirm(new ProductionConfirmRequest(
                outraReceita, bd("50"), null, hoje.minusDays(1), null, null, null));

        List<ProductionSummaryResponse> todas = productionService.list(null, null, null, null, null);
        assertEquals(3, todas.size());
        assertEquals(recente.id(), todas.get(0).id()); // mais recente primeiro
        assertEquals(antiga.id(), todas.get(2).id());

        assertEquals(2, productionService.list(hoje.minusDays(1), null, null, null, null).size());
        assertEquals(1, productionService.list(null, hoje.minusDays(2), null, null, null).size());
        assertEquals(1, productionService.list(null, null, outroProduto, null, null).size());
        assertEquals(doOutro.id(), productionService.list(null, null, outroProduto, null, null).get(0).id());
        assertEquals(3, productionService.list(null, null, null, ProductionStatus.CONFIRMED, null).size());
        assertEquals(0, productionService.list(null, null, null, ProductionStatus.DRAFT, null).size());
        assertEquals(1, productionService.list(null, null, null, null, 1).size());
    }

    @Test
    void listaComPeriodoInvertido_devolveInvalidPeriod() {
        String codigo = codigo(() -> productionService.list(hoje, hoje.minusDays(1), null, null, null));

        assertEquals("INVALID_PERIOD", codigo);
    }

    @Test
    void detalheInexistente_devolveProductionNotFound() {
        String codigo = codigo(() -> productionService.findById(999_999L));

        assertEquals("PRODUCTION_NOT_FOUND", codigo);
    }

    // ------------------------------------------------------------------ helpers

    private record Cenario(long farinhaId, long ovoId, long produtoId, long receitaId) {
    }

    /** Receita de 100 UN: Farinha 1 kg + Ovo 4 un. Compras na data informada. */
    private Cenario montar(LocalDate dataCompra, boolean comprarOvo) {
        long farinha = ingrediente("Farinha de trigo", Unit.G, false);
        long ovo = ingrediente("Ovo", Unit.UN, false);
        long produto = produto("Coxinha");
        long receita = receita(produto, "100",
                new RecipeItemRequest(farinha, bd("1"), Unit.KG),
                new RecipeItemRequest(ovo, bd("4"), Unit.UN));
        comprar(farinha, "10", Unit.KG, "40.00", dataCompra);
        if (comprarOvo) {
            comprar(ovo, "30", Unit.UN, "24.00", dataCompra);
        }
        return new Cenario(farinha, ovo, produto, receita);
    }

    private long ingrediente(String nome, Unit unidade, boolean fracao) {
        return ingredientService.create(
                new IngredientRequest(nome, "Teste", unidade, fracao, BigDecimal.ZERO, unidade)).id();
    }

    private long produto(String nome) {
        return productService.create(new ProductRequest(nome, "Teste", null, null)).id();
    }

    private long receita(long produtoId, String rendimento, RecipeItemRequest... itens) {
        return recipeService.create(produtoId, new RecipeRequest(bd(rendimento), List.of(itens))).id();
    }

    private void comprar(long ingredienteId, String qtd, Unit unidade, String total, LocalDate data) {
        purchaseService.register(new PurchaseRequest(data, null,
                List.of(new PurchaseItemRequest(ingredienteId, bd(qtd), unidade, bd(total)))));
    }

    private ProductionItemResponse item(ProductionResponse r, String parteDoNome) {
        return r.items().stream()
                .filter(i -> i.ingredient().contains(parteDoNome))
                .findFirst()
                .orElseThrow(() -> new AssertionError("item não encontrado: " + parteDoNome));
    }

    private int contar(String tabela) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + tabela, Integer.class);
    }

    private void assertNadaGravado() {
        assertEquals(0, contar("production"), "production");
        assertEquals(0, contar("production_item"), "production_item");
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM stock_movement WHERE source_type = 'PRODUCTION'", Integer.class),
                "movimentos de produção");
    }

    /** Saldo e custo médio guardados devem bater com o recálculo a partir do extrato. */
    private void assertSaldoConsistenteComExtrato(long ingredienteId) {
        Ingredient guardado = ingredientRepository.findById(ingredienteId).orElseThrow();
        var recalculado = recalculation.calculate(ingredienteId);
        assertValor(recalculado.stock().toPlainString(), guardado.currentStock());
        assertValor(recalculado.averageCost().toPlainString(), guardado.currentAverageCost());
        assertValor(movementRepository.sumQuantity(ingredienteId).toPlainString(), guardado.currentStock());
    }

    /** Ponto único que depende do nome do getter do código de erro em BusinessException. */
    private String codigo(Executable acao) {
        BusinessException e = assertThrows(BusinessException.class, acao);
        return e.getCode();
    }

    private static BigDecimal bd(String valor) {
        return new BigDecimal(valor);
    }

    private static void assertValor(String esperado, BigDecimal real) {
        assertTrue(real != null && new BigDecimal(esperado).compareTo(real) == 0,
                "esperado " + esperado + " mas foi " + real);
    }
}
