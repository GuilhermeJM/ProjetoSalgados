package br.com.salgados.domain.service;

import br.com.salgados.domain.enums.Unit;
import br.com.salgados.domain.model.StockMovement;
import br.com.salgados.dto.request.IngredientRequest;
import br.com.salgados.dto.request.ProductRequest;
import br.com.salgados.dto.request.ProductionConfirmRequest;
import br.com.salgados.dto.request.PurchaseItemRequest;
import br.com.salgados.dto.request.PurchaseRequest;
import br.com.salgados.dto.request.RecipeItemRequest;
import br.com.salgados.dto.request.RecipeRequest;
import br.com.salgados.repository.IngredientRepository;
import br.com.salgados.repository.StockMovementRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;

/**
 * T-06 — rollback real da confirmação.
 *
 * NÃO é @Transactional de propósito: se fosse, o rollback do teste mascararia (ou substituiria)
 * o rollback do serviço. Por isso os dados são limpos manualmente antes e depois de cada teste
 * (o banco em memória é compartilhado entre classes que reutilizam o mesmo contexto).
 */
@SpringBootTest
@ActiveProfiles("test")
class ProductionRollbackIntegrationTest {

    @Autowired ProductionService productionService;
    @Autowired IngredientService ingredientService;
    @Autowired ProductService productService;
    @Autowired RecipeService recipeService;
    @Autowired PurchaseService purchaseService;
    @Autowired IngredientRepository ingredientRepository;
    @Autowired JdbcTemplate jdbc;

    @MockitoSpyBean
    StockMovementRepository movementRepository;

    @BeforeEach
    void limparAntes() {
        limparDados();
    }

    @AfterEach
    void limparDepois() {
        limparDados();
    }

    private void limparDados() {
        // ordem das chaves estrangeiras; app_setting não é apagada
        for (String tabela : List.of("production_item", "production", "stock_movement", "purchase_item",
                "purchase", "recipe_item", "recipe", "product", "ingredient")) {
            jdbc.update("DELETE FROM " + tabela);
        }
    }

    @Test
    void falhaNoMeioDaConfirmacao_desfazTudo() {
        long farinha = ingredientService.create(new IngredientRequest(
                "Farinha de trigo", "Teste", Unit.G, false, BigDecimal.ZERO, Unit.G)).id();
        long ovo = ingredientService.create(new IngredientRequest(
                "Ovo", "Teste", Unit.UN, false, BigDecimal.ZERO, Unit.UN)).id();
        long produto = productService.create(new ProductRequest("Coxinha", "Teste", null, null)).id();
        long receita = recipeService.create(produto, new RecipeRequest(new BigDecimal("100"), List.of(
                new RecipeItemRequest(farinha, new BigDecimal("1"), Unit.KG),
                new RecipeItemRequest(ovo, new BigDecimal("4"), Unit.UN)))).id();
        LocalDate compra = LocalDate.now().minusDays(5);
        purchaseService.register(new PurchaseRequest(compra, null, List.of(
                new PurchaseItemRequest(farinha, new BigDecimal("10"), Unit.KG, new BigDecimal("40.00")),
                new PurchaseItemRequest(ovo, new BigDecimal("30"), Unit.UN, new BigDecimal("24.00")))));

        BigDecimal farinhaAntes = ingredientRepository.findById(farinha).orElseThrow().currentStock();
        BigDecimal ovoAntes = ingredientRepository.findById(ovo).orElseThrow().currentStock();
        int movimentosAntes = contar("stock_movement");

        // 1º movimento de produção grava de verdade; o 2º explode (falha no meio da transação)
        doCallRealMethod()
                .doThrow(new IllegalStateException("falha simulada no 2º ingrediente"))
                .when(movementRepository).insert(any(StockMovement.class));

        assertThrows(IllegalStateException.class, () -> productionService.confirm(
                new ProductionConfirmRequest(receita, new BigDecimal("200"), null, null, null, null, null)));

        assertEquals(0, contar("production"), "production");
        assertEquals(0, contar("production_item"), "production_item");
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM stock_movement WHERE movement_type = 'PRODUCTION'", Integer.class),
                "movimentos de produção");
        assertEquals(movimentosAntes, contar("stock_movement"), "total de movimentos");

        // saldos guardados voltam ao valor anterior (o apply do 1º ingrediente foi desfeito)
        assertTrue(farinhaAntes.compareTo(ingredientRepository.findById(farinha).orElseThrow().currentStock()) == 0);
        assertTrue(ovoAntes.compareTo(ingredientRepository.findById(ovo).orElseThrow().currentStock()) == 0);
    }

    private int contar(String tabela) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + tabela, Integer.class);
    }
}
