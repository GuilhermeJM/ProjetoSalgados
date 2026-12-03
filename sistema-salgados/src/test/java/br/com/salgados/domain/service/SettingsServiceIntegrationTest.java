package br.com.salgados.domain.service;

import br.com.salgados.domain.enums.Unit;
import br.com.salgados.dto.request.IngredientRequest;
import br.com.salgados.dto.request.ProductRequest;
import br.com.salgados.dto.request.ProductionSimulationRequest;
import br.com.salgados.dto.request.PurchaseItemRequest;
import br.com.salgados.dto.request.PurchaseRequest;
import br.com.salgados.dto.request.RecipeItemRequest;
import br.com.salgados.dto.request.RecipeRequest;
import br.com.salgados.dto.request.SettingsRequest;
import br.com.salgados.dto.response.SettingsResponse;
import br.com.salgados.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** M6a — configurações (margem-alvo, política de backup) e o efeito da margem na simulação. */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class SettingsServiceIntegrationTest {

    @Autowired SettingsService settingsService;
    @Autowired IngredientService ingredientService;
    @Autowired ProductService productService;
    @Autowired RecipeService recipeService;
    @Autowired PurchaseService purchaseService;
    @Autowired ProductionCalculatorService calculator;

    @Test
    void padroesDaInstalacao() {
        SettingsResponse s = settingsService.get();

        assertIgual("30", s.targetMarginPercent());
        assertTrue(s.backupAutoOnExit());
        assertEquals(7, s.backupKeepDaily());
        assertEquals(4, s.backupKeepWeekly());
        assertEquals("", s.backupExtraDir());
        assertTrue(s.backupDir().endsWith("backups"));
    }

    @Test
    void atualizaEPersisteTudo(@TempDir Path pendrive) {
        SettingsResponse salvo = settingsService.update(
                new SettingsRequest(new BigDecimal("42.5"), false, 10, 2, pendrive.toString()));

        assertIgual("42.5", salvo.targetMarginPercent());
        SettingsResponse lido = settingsService.get();
        assertIgual("42.5", lido.targetMarginPercent());
        assertEquals(false, lido.backupAutoOnExit());
        assertEquals(10, lido.backupKeepDaily());
        assertEquals(2, lido.backupKeepWeekly());
        assertEquals(pendrive.toString(), lido.backupExtraDir());
    }

    @Test
    void pastaExtraEmBrancoEhAceitaELimpaAConfiguracao(@TempDir Path pendrive) {
        settingsService.update(new SettingsRequest(new BigDecimal("30"), true, 7, 4, pendrive.toString()));

        settingsService.update(new SettingsRequest(new BigDecimal("30"), true, 7, 4, "   "));

        assertEquals("", settingsService.get().backupExtraDir());
    }

    @Test
    void margemForaDaFaixaEhRecusada() {
        assertEquals("INVALID_MARGIN", codigo(() -> settingsService.update(
                new SettingsRequest(new BigDecimal("100"), true, 7, 4, null))));
        assertEquals("INVALID_MARGIN", codigo(() -> settingsService.update(
                new SettingsRequest(new BigDecimal("-1"), true, 7, 4, null))));
    }

    @Test
    void valoresInvalidosSaoRecusadosENadaEhGravado(@TempDir Path pasta) {
        SettingsResponse antes = settingsService.get();

        assertEquals("INVALID_SETTING", codigo(() -> settingsService.update(
                new SettingsRequest(new BigDecimal("40"), true, 0, 4, null))));
        assertEquals("INVALID_SETTING", codigo(() -> settingsService.update(
                new SettingsRequest(new BigDecimal("40"), true, 7, -1, null))));
        assertEquals("INVALID_SETTING", codigo(() -> settingsService.update(
                new SettingsRequest(new BigDecimal("40"), null, 7, 4, null))));
        assertEquals("INVALID_SETTING", codigo(() -> settingsService.update(
                new SettingsRequest(new BigDecimal("40"), true, 7, 4, pasta.resolve("nao-existe").toString()))));

        assertEquals(antes, settingsService.get());
    }

    @Test
    void margemSalvaPassaAValerNaSimulacaoQuandoNaoEhInformada() {
        long receita = montarReceita();

        settingsService.update(new SettingsRequest(new BigDecimal("30"), true, 7, 4, null));
        var com30 = calculator.simulate(new ProductionSimulationRequest(receita, new BigDecimal("100"), null, true, null));
        settingsService.update(new SettingsRequest(new BigDecimal("40"), true, 7, 4, null));
        var com40 = calculator.simulate(new ProductionSimulationRequest(receita, new BigDecimal("100"), null, true, null));

        assertIgual("30", com30.marginPercent());
        assertIgual("40", com40.marginPercent());
        assertTrue(com40.suggestedUnitPrice().compareTo(com30.suggestedUnitPrice()) > 0,
                "margem maior => preço sugerido maior");
    }

    // ---- helpers

    private long montarReceita() {
        String sufixo = String.valueOf(System.nanoTime());
        long farinha = ingredientService.create(new IngredientRequest(
                "Farinha " + sufixo, "Teste", Unit.G, false, BigDecimal.ZERO, Unit.G)).id();
        long produto = productService.create(new ProductRequest("Coxinha " + sufixo, "Teste", null, null)).id();
        long receita = recipeService.create(produto, new RecipeRequest(new BigDecimal("100"), List.of(
                new RecipeItemRequest(farinha, new BigDecimal("1"), Unit.KG)))).id();
        purchaseService.register(new PurchaseRequest(LocalDate.now().minusDays(1), null, List.of(
                new PurchaseItemRequest(farinha, new BigDecimal("10"), Unit.KG, new BigDecimal("40.00")))));
        return receita;
    }

    private static void assertIgual(String esperado, BigDecimal real) {
        assertTrue(real != null && new BigDecimal(esperado).compareTo(real) == 0,
                "esperado " + esperado + " mas foi " + real);
    }

    /** Ponto único que depende do nome do getter do código de erro em BusinessException. */
    private String codigo(Executable acao) {
        return assertThrows(BusinessException.class, acao).getCode();
    }
}
