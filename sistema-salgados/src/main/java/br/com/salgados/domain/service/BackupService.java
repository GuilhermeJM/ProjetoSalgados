package br.com.salgados.domain.service;

import br.com.salgados.config.AppProperties;
import br.com.salgados.config.PendingRestore;
import br.com.salgados.domain.enums.BackupType;
import br.com.salgados.domain.model.BackupInfo;
import br.com.salgados.domain.model.BackupValidation;
import br.com.salgados.domain.model.Ingredient;
import br.com.salgados.domain.model.RestoreResult;
import br.com.salgados.exception.BusinessException;
import br.com.salgados.exception.NotFoundException;
import br.com.salgados.repository.AppSettingRepository;
import br.com.salgados.repository.IngredientRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Service;
import org.sqlite.SQLiteConfig;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Backup, validação e restauração do banco SQLite (M6a, RF-15, T-11).
 *
 * <p><b>Sem {@code @Transactional}</b> de propósito: {@code VACUUM INTO} e {@code restore from}
 * não podem rodar dentro de transação. Nenhuma rota recebe caminho de arquivo: backups são
 * referenciados só por nome validado ({@link BackupNaming}) dentro da pasta de backups.
 *
 * <p>Comportamento do driver confirmado em teste real (sqlite-jdbc): {@code VACUUM INTO} recusa destino
 * já existente; {@code restore from} exige o caminho entre aspas simples e, <b>com arquivo corrompido,
 * não falha</b>, por isso a validação ANTES de restaurar é obrigatória.
 */
@Service
public class BackupService {

    private static final Logger log = LoggerFactory.getLogger(BackupService.class);

    /** Tabelas sem as quais um arquivo não é aceito como backup. (production* pode faltar em versões antigas.) */
    static final List<String> ESSENTIAL_TABLES = List.of(
            "ingredient", "product", "recipe", "recipe_item",
            "purchase", "purchase_item", "stock_movement", "app_setting");

    private final JdbcTemplate jdbc;
    private final DataSource dataSource;
    private final AppProperties properties;
    private final AppSettingRepository settings;
    private final IngredientRepository ingredients;
    private final StockRecalculationService recalculation;
    private final Clock clock;
    private final Object lock = new Object();

    public BackupService(JdbcTemplate jdbc,
                         DataSource dataSource,
                         AppProperties properties,
                         AppSettingRepository settings,
                         IngredientRepository ingredients,
                         StockRecalculationService recalculation,
                         Clock clock) {
        this.jdbc = jdbc;
        this.dataSource = dataSource;
        this.properties = properties;
        this.settings = settings;
        this.ingredients = ingredients;
        this.recalculation = recalculation;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ criar

    /** Cria o backup (cópia consistente do banco ativo), verifica o arquivo gerado e copia para a pasta extra. */
    public BackupInfo create(BackupType type) {
        synchronized (lock) {
            Path dir = backupDirectory();
            LocalDateTime at = LocalDateTime.now(clock).withNano(0);
            Path target;
            do { // nome já usado (dois backups no mesmo segundo): avança 1 s; VACUUM INTO nunca sobrescreve
                target = dir.resolve(BackupNaming.fileName(type, at));
                at = at.plusSeconds(1);
            } while (Files.exists(target));

            try {
                writeSnapshot(target);
            } catch (RuntimeException e) {
                deleteQuietly(target);
                log.error("Falha ao criar backup", e);
                throw new BusinessException("BACKUP_FAILED",
                        "Não foi possível criar o backup. Verifique o espaço em disco e as permissões da pasta de backups.");
            }

            BackupValidation check = inspect(target);
            // O backup de segurança só exige integridade: um banco atual com problema de chaves
            // estrangeiras não pode impedir a restauração que justamente o conserta.
            boolean acceptable = type == BackupType.PRE_RESTORE ? check.integrityOk() : check.valid();
            if (!acceptable) {
                deleteQuietly(target);
                throw new BusinessException("BACKUP_FAILED",
                        "O backup foi gerado, mas a verificação falhou e ele foi descartado: " + check.message());
            }

            BackupInfo info = describe(target).orElseThrow();
            return info.withWarning(copyToExtraDir(target));
        }
    }

    private void writeSnapshot(Path target) {
        String quoted = quote(target);
        try {
            jdbc.execute("VACUUM INTO " + quoted);
        } catch (DataAccessException first) {
            log.warn("VACUUM INTO falhou ({}); tentando o comando 'backup to' do driver.", first.getMessage());
            deleteQuietly(target);
            jdbc.execute("backup to " + quoted);
        }
    }

    /** Cópia extra (ex.: pendrive). Falha vira aviso e NÃO invalida o backup principal. */
    private String copyToExtraDir(Path file) {
        String extra = settings.find(SettingsService.KEY_EXTRA_DIR).orElse("").trim();
        if (extra.isEmpty()) {
            return null;
        }
        try {
            Path dir = Path.of(extra);
            if (!Files.isDirectory(dir) || !Files.isWritable(dir)) {
                return "O backup foi salvo, mas a pasta de cópia extra não existe ou não pode ser gravada: " + extra;
            }
            Files.copy(file, dir.resolve(file.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING);
            return null;
        } catch (IOException | InvalidPathException e) {
            log.warn("Falha na cópia extra do backup", e);
            return "O backup foi salvo, mas não foi possível copiá-lo para a pasta extra: " + extra;
        }
    }

    // ------------------------------------------------------------------ listar

    /** Mais recente primeiro. Arquivos fora do padrão de nome são ignorados. */
    public List<BackupInfo> list() {
        Path dir = properties.getBackupDir();
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<BackupInfo> result = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(Files::isRegularFile)
                    .forEach(f -> describe(f).ifPresent(result::add));
        } catch (IOException e) {
            log.warn("Não foi possível listar a pasta de backups", e);
        }
        result.sort(Comparator.comparing(BackupInfo::createdAt).reversed()
                .thenComparing(BackupInfo::fileName, Comparator.reverseOrder()));
        return result;
    }

    // ------------------------------------------------------------------ validar

    /** Não altera nada. */
    public BackupValidation validate(String fileName) {
        return inspect(resolve(fileName));
    }

    // ------------------------------------------------------------------ restaurar

    /**
     * Validar → backup PRE_RESTORE do banco atual (se falhar, aborta) → restaurar no banco aberto →
     * reexecutar o schema → verificar integridade → conferir estoque x extrato.
     */
    public RestoreResult restore(String fileName, boolean confirmed) {
        if (!confirmed) {
            throw new BusinessException("RESTORE_CONFIRMATION_REQUIRED",
                    "Confirme a restauração: o estado atual do sistema será substituído pelo do backup.");
        }
        synchronized (lock) {
            Path source = resolve(fileName);

            BackupValidation validation = inspect(source);
            if (!validation.valid()) { // banco atual intocado
                throw new BusinessException("INVALID_BACKUP_FILE", validation.message());
            }

            BackupInfo safety = create(BackupType.PRE_RESTORE); // falhou => BACKUP_FAILED e nada foi alterado

            Path temporaryCopy = null;
            try {
                Path restorable = source;
                if (source.toAbsolutePath().toString().indexOf('\'') >= 0) {
                    // o comando 'restore from' do driver não interpreta aspas simples escapadas no caminho:
                    // restaura a partir de uma cópia temporária com nome seguro
                    temporaryCopy = Files.createTempFile("salgados-restore-", ".db");
                    Files.copy(source, temporaryCopy, StandardCopyOption.REPLACE_EXISTING);
                    restorable = temporaryCopy;
                }
                jdbc.execute("restore from " + quote(restorable));
            } catch (IOException | DataAccessException e) {
                log.error("Restauração em linha falhou; agendando para o próximo início", e);
                scheduleForNextStart(source, safety);
            } finally {
                if (temporaryCopy != null) {
                    deleteQuietly(temporaryCopy);
                }
            }

            runSchema(); // cria tabelas/seeds que um backup antigo não tinha (idempotente)
            jdbc.execute("PRAGMA foreign_keys = ON");
            boolean integrityOk = liveIntegrityOk();
            int divergences = countDivergences();
            log.info("Banco restaurado de {} (integridade={}, divergências={})", fileName, integrityOk, divergences);
            return new RestoreResult(fileName, safety.fileName(), integrityOk, divergences);
        }
    }

    /** Plano B: grava a restauração pendente e pede para reiniciar. Sempre lança. */
    private void scheduleForNextStart(Path source, BackupInfo safety) {
        try {
            PendingRestore.register(properties.getDataDir(), source);
        } catch (IOException e) {
            throw new BusinessException("RESTORE_FAILED",
                    "Não foi possível restaurar o backup e também não foi possível agendar a restauração. "
                            + "O sistema continua com os dados atuais (backup de segurança: " + safety.fileName() + ").");
        }
        throw new BusinessException("RESTORE_PENDING_RESTART",
                "Não foi possível restaurar com o sistema aberto. A restauração foi agendada: feche o sistema e abra "
                        + "novamente para concluir. Os dados atuais continuam intactos até lá (backup de segurança: "
                        + safety.fileName() + ").");
    }

    private void runSchema() {
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator(new ClassPathResource("schema.sql"));
        populator.setSqlScriptEncoding("UTF-8");
        populator.execute(dataSource);
    }

    private boolean liveIntegrityOk() {
        List<String> rows = jdbc.queryForList("PRAGMA integrity_check", String.class);
        return rows.size() == 1 && "ok".equalsIgnoreCase(rows.get(0));
    }

    /** Ingredientes cujo saldo/custo guardado difere do recalculado a partir do extrato. */
    private int countDivergences() {
        int divergences = 0;
        for (Ingredient ing : ingredients.search(null, null, null)) {
            try {
                var calc = recalculation.calculate(ing.id());
                boolean sameStock = ing.currentStock().compareTo(calc.stock()) == 0;
                boolean sameCost = ing.currentAverageCost().compareTo(calc.averageCost()) == 0;
                if (!sameStock || !sameCost) {
                    divergences++;
                }
            } catch (RuntimeException e) {
                log.warn("Ingrediente {} não pôde ser conferido após a restauração", ing.id(), e);
                divergences++;
            }
        }
        return divergences;
    }

    // ------------------------------------------------------------------ retenção e automático

    /** Apaga só arquivos AUTO fora da política (7 diários + 4 semanais por padrão). Devolve quantos apagou. */
    public int pruneAutomatic() {
        synchronized (lock) {
            int keepDaily = intSetting(SettingsService.KEY_KEEP_DAILY, SettingsService.DEFAULT_KEEP_DAILY);
            int keepWeekly = intSetting(SettingsService.KEY_KEEP_WEEKLY, SettingsService.DEFAULT_KEEP_WEEKLY);
            List<BackupInfo> autos = list().stream().filter(b -> b.type() == BackupType.AUTO).toList();
            int deleted = 0;
            for (BackupInfo b : BackupRetention.toDelete(autos, keepDaily, keepWeekly)) {
                try {
                    if (Files.deleteIfExists(properties.getBackupDir().resolve(b.fileName()))) {
                        deleted++;
                    }
                } catch (IOException e) {
                    log.warn("Não foi possível apagar o backup antigo {}", b.fileName(), e);
                }
            }
            return deleted;
        }
    }

    /** No máximo um AUTO por dia. Nunca lança: falha é logada e não impede o encerramento. */
    public void backupOnShutdownIfNeeded() {
        try {
            boolean enabled = settings.find(SettingsService.KEY_AUTO_ON_EXIT)
                    .map(v -> !"false".equalsIgnoreCase(v.trim())).orElse(true);
            if (!enabled) {
                return;
            }
            LocalDate today = LocalDate.now(clock);
            boolean alreadyToday = list().stream()
                    .anyMatch(b -> b.type() == BackupType.AUTO && b.createdAt().toLocalDate().equals(today));
            if (alreadyToday) {
                return;
            }
            BackupInfo created = create(BackupType.AUTO);
            if (created.warning() != null) {
                log.warn("Backup automático: {}", created.warning());
            }
            int removed = pruneAutomatic();
            log.info("Backup automático {} criado; {} antigo(s) removido(s).", created.fileName(), removed);
        } catch (Exception e) {
            log.error("Backup automático ao encerrar falhou (o encerramento continua)", e);
        }
    }

    // ------------------------------------------------------------------ auxiliares

    private Path backupDirectory() {
        Path dir = properties.getBackupDir();
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new BusinessException("BACKUP_FAILED", "Não foi possível acessar a pasta de backups: " + dir);
        }
        return dir;
    }

    /** Nome validado pelo padrão + arquivo existente na pasta de backups; nunca aceita caminho. */
    Path resolve(String fileName) {
        if (BackupNaming.parse(fileName).isEmpty()) {
            throw new BusinessException("INVALID_BACKUP_NAME", "Nome de backup inválido.");
        }
        Path dir = properties.getBackupDir().toAbsolutePath().normalize();
        Path file = dir.resolve(fileName).normalize();
        if (!dir.equals(file.getParent())) {
            throw new BusinessException("INVALID_BACKUP_NAME", "Nome de backup inválido.");
        }
        if (!Files.isRegularFile(file)) {
            throw new NotFoundException("BACKUP_NOT_FOUND", "Backup não encontrado: " + fileName);
        }
        return file;
    }

    private java.util.Optional<BackupInfo> describe(Path file) {
        return BackupNaming.parse(file.getFileName().toString()).map(parsed -> {
            try {
                return new BackupInfo(file.getFileName().toString(), parsed.type(), parsed.createdAt(),
                        Files.size(file), null);
            } catch (IOException e) {
                return new BackupInfo(file.getFileName().toString(), parsed.type(), parsed.createdAt(), 0L, null);
            }
        });
    }

    /** Abre o arquivo com uma conexão SEPARADA e somente leitura (nunca altera o arquivo nem o banco ativo). */
    BackupValidation inspect(Path file) {
        String name = file.getFileName().toString();
        SQLiteConfig config = new SQLiteConfig();
        config.setReadOnly(true);
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath(), config.toProperties())) {
            List<String> integrity = column(c, "PRAGMA integrity_check");
            boolean integrityOk = integrity.size() == 1 && "ok".equalsIgnoreCase(integrity.get(0));
            boolean fkOk = column(c, "PRAGMA foreign_key_check").isEmpty();
            Set<String> tables = new HashSet<>(column(c, "SELECT name FROM sqlite_master WHERE type = 'table'"));
            List<String> missing = ESSENTIAL_TABLES.stream().filter(t -> !tables.contains(t)).toList();

            if (!integrityOk) {
                return new BackupValidation(name, false, false, missing,
                        "O arquivo está danificado (verificação de integridade falhou).");
            }
            if (!missing.isEmpty()) {
                return new BackupValidation(name, false, true, missing,
                        "O arquivo não é um backup deste sistema: faltam as tabelas " + String.join(", ", missing) + ".");
            }
            if (!fkOk) {
                return new BackupValidation(name, false, true, List.of(),
                        "O arquivo tem registros que apontam para dados inexistentes (chaves estrangeiras inválidas).");
            }
            return new BackupValidation(name, true, true, List.of(), "Backup íntegro e completo.");
        } catch (SQLException e) {
            return new BackupValidation(name, false, false, List.of(),
                    "O arquivo não é um banco SQLite válido.");
        }
    }

    private static List<String> column(Connection c, String sql) throws SQLException {
        List<String> values = new ArrayList<>();
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                values.add(rs.getString(1));
            }
        }
        return values;
    }

    /** Caminho gerado pelo sistema, entre aspas simples (exigido pelo driver; protege contra espaços). */
    private static String quote(Path path) {
        return "'" + path.toAbsolutePath().toString().replace("'", "''") + "'";
    }

    private int intSetting(String key, int fallback) {
        return settings.find(key).map(v -> {
            try {
                return Integer.parseInt(v.trim());
            } catch (NumberFormatException e) {
                return fallback;
            }
        }).orElse(fallback);
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("Não foi possível remover {}", file, e);
        }
    }
}
