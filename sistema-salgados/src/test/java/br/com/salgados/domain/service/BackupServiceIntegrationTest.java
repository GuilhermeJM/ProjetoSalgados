package br.com.salgados.domain.service;

import br.com.salgados.domain.enums.BackupType;
import br.com.salgados.domain.enums.Unit;
import br.com.salgados.domain.model.BackupInfo;
import br.com.salgados.domain.model.BackupValidation;
import br.com.salgados.domain.model.RestoreResult;
import br.com.salgados.dto.request.IngredientRequest;
import br.com.salgados.dto.request.ProductRequest;
import br.com.salgados.dto.request.ProductionConfirmRequest;
import br.com.salgados.dto.request.PurchaseItemRequest;
import br.com.salgados.dto.request.PurchaseRequest;
import br.com.salgados.dto.request.RecipeItemRequest;
import br.com.salgados.dto.request.RecipeRequest;
import br.com.salgados.exception.BusinessException;
import br.com.salgados.repository.AppSettingRepository;
import br.com.salgados.repository.IngredientRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M6a — backup e restauração (T-11) com o sistema real: todos os services, banco SQLite em ARQUIVO
 * temporário próprio (contexto separado do banco em memória dos outros testes).
 *
 * NÃO é @Transactional: VACUUM INTO e "restore from" não rodam dentro de transação, e a restauração
 * troca o conteúdo inteiro do banco.
 */
@SpringBootTest
@ActiveProfiles("test")
class BackupServiceIntegrationTest {

    private static final Path RAIZ;

    static {
        try {
            RAIZ = Files.createTempDirectory("salgados-backup-it");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void propriedades(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + RAIZ.resolve("empresa.db") + "?foreign_keys=on");
        registry.add("app.data-dir", RAIZ::toString);
        registry.add("app.backup-dir", () -> RAIZ.resolve("backups").toString());
    }

    @Autowired BackupService backupService;
    @Autowired SettingsService settingsService;
    @Autowired AppSettingRepository settings;
    @Autowired IngredientService ingredientService;
    @Autowired ProductService productService;
    @Autowired RecipeService recipeService;
    @Autowired PurchaseService purchaseService;
    @Autowired ProductionService productionService;
    @Autowired IngredientRepository ingredientRepository;
    @Autowired JdbcTemplate jdbc;

    private final LocalDate hoje = LocalDate.now();

    @BeforeEach
    void limparPastaDeBackupsEConfiguracoes() throws IOException {
        Path pasta = RAIZ.resolve("backups");
        if (Files.isDirectory(pasta)) {
            try (Stream<Path> arquivos = Files.list(pasta)) {
                for (Path f : arquivos.toList()) {
                    Files.delete(f);
                }
            }
        }
        settings.upsert(SettingsService.KEY_AUTO_ON_EXIT, "true");
        settings.upsert(SettingsService.KEY_KEEP_DAILY, "7");
        settings.upsert(SettingsService.KEY_KEEP_WEEKLY, "4");
        settings.upsert(SettingsService.KEY_EXTRA_DIR, "");
    }

    // ------------------------------------------------------------------ T-11

    @Test
    void t11_restaurarBackupDevolveOSistemaAoEstadoDoBackup() {
        Cenario c = montar();
        Estado antes = capturar(c);

        BackupInfo backup = backupService.create(BackupType.MANUAL);
        assertEquals(BackupType.MANUAL, backup.type());
        assertTrue(backup.sizeBytes() > 0);
        assertNull(backup.warning());
        assertTrue(backupService.validate(backup.fileName()).valid());

        // muda o sistema depois do backup: compra (saldo e custo médio), outra produção e uma configuração
        comprar(c.farinhaId, "5", Unit.KG, "50.00", hoje);
        produzir(c, "50");
        settings.upsert(SettingsService.KEY_KEEP_DAILY, "3");
        Estado depois = capturar(c);
        assertNotEquals(antes.contagens, depois.contagens, "o sistema precisa ter mudado depois do backup");

        RestoreResult resultado = backupService.restore(backup.fileName(), true);

        assertTrue(resultado.integrityOk());
        assertEquals(0, resultado.reconciliationDivergences(), "saldo e custo médio batem com o extrato");
        assertEquals(backup.fileName(), resultado.restoredFrom());

        Estado restaurado = capturar(c);
        assertEquals(antes.contagens, restaurado.contagens);
        assertIgual(antes.saldoFarinha, restaurado.saldoFarinha);
        assertIgual(antes.custoFarinha, restaurado.custoFarinha);
        assertIgual(antes.saldoOvo, restaurado.saldoOvo);
        assertIgual(antes.totalProducao, restaurado.totalProducao);
        assertEquals("7", settings.find(SettingsService.KEY_KEEP_DAILY).orElseThrow(),
                "configuração volta ao valor do backup");

        // backup de segurança do estado "depois" foi criado e é válido
        BackupInfo seguranca = backupService.list().stream()
                .filter(b -> b.fileName().equals(resultado.preRestoreBackup())).findFirst().orElseThrow();
        assertEquals(BackupType.PRE_RESTORE, seguranca.type());
        assertTrue(backupService.validate(seguranca.fileName()).valid());

        // o sistema segue funcionando depois de restaurar (escrita, chaves estrangeiras, integridade)
        comprar(c.farinhaId, "1", Unit.KG, "9.00", hoje);
        assertEquals("ok", jdbc.queryForList("PRAGMA integrity_check", String.class).get(0));
        assertEquals(1, jdbc.queryForObject("PRAGMA foreign_keys", Integer.class));
    }

    @Test
    void restaurarOBackupDeSegurancaDesfazARestauracao() {
        Cenario c = montar();
        BackupInfo backup = backupService.create(BackupType.MANUAL);
        comprar(c.farinhaId, "5", Unit.KG, "50.00", hoje);
        Estado comMudanca = capturar(c);

        RestoreResult primeira = backupService.restore(backup.fileName(), true);
        backupService.restore(primeira.preRestoreBackup(), true);

        Estado voltou = capturar(c);
        assertEquals(comMudanca.contagens, voltou.contagens);
        assertIgual(comMudanca.saldoFarinha, voltou.saldoFarinha);
    }

    // ------------------------------------------------------------------ criar e listar

    @Test
    void backupManualEhVerificadoEAparecaNaLista() {
        montar();

        BackupInfo info = backupService.create(BackupType.MANUAL);

        assertTrue(info.fileName().matches("empresa-manual-\\d{8}-\\d{6}\\.db"));
        assertTrue(Files.exists(RAIZ.resolve("backups").resolve(info.fileName())));
        assertTrue(backupService.list().stream().anyMatch(b -> b.fileName().equals(info.fileName())));
    }

    @Test
    void doisBackupsSeguidosNaoSobrescrevemUmAoOutro() {
        montar();

        BackupInfo a = backupService.create(BackupType.MANUAL);
        BackupInfo b = backupService.create(BackupType.MANUAL);

        assertNotEquals(a.fileName(), b.fileName());
        assertEquals(2, backupService.list().size());
    }

    @Test
    void copiaExtraEhFeitaEFalhaNelaViraAvisoSemInvalidarOBackup(@TempDir Path pendrive) {
        montar();
        settings.upsert(SettingsService.KEY_EXTRA_DIR, pendrive.toString());

        BackupInfo comCopia = backupService.create(BackupType.MANUAL);

        assertNull(comCopia.warning());
        assertTrue(Files.exists(pendrive.resolve(comCopia.fileName())));

        settings.upsert(SettingsService.KEY_EXTRA_DIR, pendrive.resolve("nao-existe").toString());
        BackupInfo semCopia = backupService.create(BackupType.MANUAL);

        assertNotNull(semCopia.warning());
        assertTrue(backupService.validate(semCopia.fileName()).valid());
    }

    // ------------------------------------------------------------------ validação e recusas

    @Test
    void arquivoCorrompidoOuDeOutroBancoEhRecusadoESistemaFicaIntacto() throws Exception {
        Cenario c = montar();
        Path pasta = Files.createDirectories(RAIZ.resolve("backups"));
        byte[] lixo = new byte[6000];
        new Random(3).nextBytes(lixo);
        Files.write(pasta.resolve("empresa-manual-20200101-000000.db"), lixo);
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + pasta.resolve("empresa-manual-20200102-000000.db"));
             Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE outra_coisa (id INTEGER)");
        }
        Estado antes = capturar(c);

        BackupValidation corrompido = backupService.validate("empresa-manual-20200101-000000.db");
        assertFalse(corrompido.valid());
        assertFalse(corrompido.integrityOk());

        BackupValidation outroBanco = backupService.validate("empresa-manual-20200102-000000.db");
        assertFalse(outroBanco.valid());
        assertTrue(outroBanco.missingTables().contains("ingredient"));

        assertEquals("INVALID_BACKUP_FILE", codigo(() -> backupService.restore("empresa-manual-20200101-000000.db", true)));
        assertEquals("INVALID_BACKUP_FILE", codigo(() -> backupService.restore("empresa-manual-20200102-000000.db", true)));

        assertEquals(antes.contagens, capturar(c).contagens);
        assertTrue(backupService.list().stream().noneMatch(b -> b.type() == BackupType.PRE_RESTORE),
                "a validação falha antes de criar o backup de segurança");
    }

    @Test
    void restauracaoExigeConfirmacaoENomeValido() {
        montar();
        BackupInfo backup = backupService.create(BackupType.MANUAL);

        assertEquals("RESTORE_CONFIRMATION_REQUIRED", codigo(() -> backupService.restore(backup.fileName(), false)));
        assertEquals("INVALID_BACKUP_NAME", codigo(() -> backupService.restore("../../etc/passwd", true)));
        assertEquals("INVALID_BACKUP_NAME", codigo(() -> backupService.validate("empresa-manual-20261203-101530.db/../x")));
        assertEquals("INVALID_BACKUP_NAME", codigo(() -> backupService.restore("", true)));
        assertEquals("BACKUP_NOT_FOUND", codigo(() -> backupService.restore("empresa-manual-20250101-000000.db", true)));
    }

    @Test
    void backupAntigoSemTabelasDeProducaoEhRestauradoERecriaAsTabelasPeloSchema() throws Exception {
        montar();
        BackupInfo base = backupService.create(BackupType.MANUAL);
        Path pasta = RAIZ.resolve("backups");
        Path antigo = pasta.resolve("empresa-manual-20200301-000000.db");
        Files.copy(pasta.resolve(base.fileName()), antigo);
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + antigo);
             Statement st = conn.createStatement()) {
            st.execute("DROP TABLE production_item");
            st.execute("DROP TABLE production");
        }
        assertTrue(backupService.validate(antigo.getFileName().toString()).valid());

        backupService.restore(antigo.getFileName().toString(), true);

        assertEquals(0, contar("production"));
        assertEquals(0, contar("production_item"));
    }

    // ------------------------------------------------------------------ automático e retenção

    @Test
    void backupAutomaticoAoEncerrarEhNoMaximoUmPorDiaEPodeSerDesligado() throws IOException {
        montar();

        backupService.backupOnShutdownIfNeeded();
        backupService.backupOnShutdownIfNeeded();

        assertEquals(1, backupService.list().stream().filter(b -> b.type() == BackupType.AUTO).count());

        limparPastaDeBackupsEConfiguracoes();
        settings.upsert(SettingsService.KEY_AUTO_ON_EXIT, "false");
        backupService.backupOnShutdownIfNeeded();

        assertEquals(0, backupService.list().size());
    }

    @Test
    void retencaoApagaSomenteAutomaticosAntigos() throws IOException {
        montar();
        BackupInfo base = backupService.create(BackupType.MANUAL);
        Path pasta = RAIZ.resolve("backups");
        for (String nome : List.of(
                "empresa-auto-20261130-230000.db", "empresa-auto-20261129-230000.db",
                "empresa-auto-20261128-230000.db", "empresa-manual-20200101-000000.db",
                "empresa-pre-restore-20200101-000000.db")) {
            Files.copy(pasta.resolve(base.fileName()), pasta.resolve(nome));
        }
        settings.upsert(SettingsService.KEY_KEEP_DAILY, "1");
        settings.upsert(SettingsService.KEY_KEEP_WEEKLY, "0");

        assertEquals(2, backupService.pruneAutomatic());

        List<String> restantes = backupService.list().stream().map(BackupInfo::fileName).toList();
        assertTrue(restantes.contains("empresa-auto-20261130-230000.db"));
        assertFalse(restantes.contains("empresa-auto-20261129-230000.db"));
        assertFalse(restantes.contains("empresa-auto-20261128-230000.db"));
        assertTrue(restantes.contains("empresa-manual-20200101-000000.db"), "manual nunca é apagado");
        assertTrue(restantes.contains("empresa-pre-restore-20200101-000000.db"), "segurança nunca é apagado");
        assertTrue(restantes.contains(base.fileName()));
    }

    // ------------------------------------------------------------------ helpers

    private record Cenario(long farinhaId, long ovoId, long produtoId, long receitaId) {
    }

    private record Estado(Map<String, Integer> contagens, BigDecimal saldoFarinha, BigDecimal custoFarinha,
                          BigDecimal saldoOvo, BigDecimal totalProducao) {
    }

    /** Receita de 100 UN (Farinha 1 kg + Ovo 4 un), compras de 5 dias atrás e uma produção confirmada. */
    private Cenario montar() {
        String sufixo = String.valueOf(System.nanoTime());
        long farinha = ingredientService.create(new IngredientRequest(
                "Farinha " + sufixo, "Teste", Unit.G, false, BigDecimal.ZERO, Unit.G)).id();
        long ovo = ingredientService.create(new IngredientRequest(
                "Ovo " + sufixo, "Teste", Unit.UN, false, BigDecimal.ZERO, Unit.UN)).id();
        long produto = productService.create(new ProductRequest("Coxinha " + sufixo, "Teste", null, null)).id();
        long receita = recipeService.create(produto, new RecipeRequest(new BigDecimal("100"), List.of(
                new RecipeItemRequest(farinha, new BigDecimal("1"), Unit.KG),
                new RecipeItemRequest(ovo, new BigDecimal("4"), Unit.UN)))).id();
        comprar(farinha, "10", Unit.KG, "40.00", hoje.minusDays(5));
        comprar(ovo, "30", Unit.UN, "24.00", hoje.minusDays(5));
        Cenario c = new Cenario(farinha, ovo, produto, receita);
        produzir(c, "100");
        return c;
    }

    private void comprar(long ingredienteId, String quantidade, Unit unidade, String total, LocalDate data) {
        purchaseService.register(new PurchaseRequest(data, null, List.of(
                new PurchaseItemRequest(ingredienteId, new BigDecimal(quantidade), unidade, new BigDecimal(total)))));
    }

    private void produzir(Cenario c, String quantidade) {
        productionService.confirm(new ProductionConfirmRequest(
                c.receitaId, new BigDecimal(quantidade), null, null, null, null, null));
    }

    private Estado capturar(Cenario c) {
        Map<String, Integer> contagens = new LinkedHashMap<>();
        for (String tabela : List.of("ingredient", "product", "recipe", "recipe_item", "purchase", "purchase_item",
                "stock_movement", "production", "production_item", "app_setting")) {
            contagens.put(tabela, contar(tabela));
        }
        var farinha = ingredientRepository.findById(c.farinhaId).orElseThrow();
        var ovo = ingredientRepository.findById(c.ovoId).orElseThrow();
        BigDecimal total = productionService.list(null, null, c.produtoId, null, null).stream()
                .map(p -> p.totalCost()).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Estado(contagens, farinha.currentStock(), farinha.currentAverageCost(), ovo.currentStock(), total);
    }

    private int contar(String tabela) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + tabela, Integer.class);
    }

    private static void assertIgual(BigDecimal esperado, BigDecimal real) {
        assertTrue(esperado.compareTo(real) == 0, "esperado " + esperado + " mas foi " + real);
    }

    /** Ponto único que depende do nome do getter do código de erro em BusinessException. */
    private String codigo(Executable acao) {
        return assertThrows(BusinessException.class, acao).getCode();
    }
}
