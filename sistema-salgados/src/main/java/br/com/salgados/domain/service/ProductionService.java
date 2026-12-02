package br.com.salgados.domain.service;

import br.com.salgados.domain.enums.MovementType;
import br.com.salgados.domain.enums.ProductionStatus;
import br.com.salgados.domain.enums.SourceType;
import br.com.salgados.domain.enums.Unit;
import br.com.salgados.domain.enums.RecipeStatus;
import br.com.salgados.domain.model.Ingredient;
import br.com.salgados.domain.model.Product;
import br.com.salgados.domain.model.Production;
import br.com.salgados.domain.model.ProductionItem;
import br.com.salgados.domain.model.Recipe;
import br.com.salgados.domain.model.RecipeItem;
import br.com.salgados.domain.model.StockMovement;
import br.com.salgados.dto.request.ProductionConfirmItemRequest;
import br.com.salgados.dto.request.ProductionConfirmRequest;
import br.com.salgados.dto.response.ProductionItemResponse;
import br.com.salgados.dto.response.ProductionResponse;
import br.com.salgados.dto.response.ProductionSummaryResponse;
import br.com.salgados.exception.BusinessException;
import br.com.salgados.exception.NotFoundException;
import br.com.salgados.repository.IngredientRepository;
import br.com.salgados.repository.ProductRepository;
import br.com.salgados.repository.ProductionRepository;
import br.com.salgados.repository.RecipeRepository;
import br.com.salgados.repository.StockMovementRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Confirmação transacional de produção (M5) e consulta ao histórico.
 *
 * <p>Ordem da confirmação: (1) valida tudo antes de gravar; (2) grava {@code production} e
 * {@code production_item} (snapshots); (3) grava um movimento {@code PRODUCTION} negativo por
 * ingrediente consumido e recalcula o saldo. Qualquer falha desfaz tudo (rollback integral).
 *
 * <p>Não usar {@code readOnly = true} (armadilha do driver SQLite, ver contexto seção 2).
 */
@Service
public class ProductionService {

    private static final int DEFAULT_LIMIT = 500;
    private static final int MAX_LIMIT = 2000;

    private final ProductionRepository productions;
    private final RecipeRepository recipes;
    private final ProductRepository products;
    private final IngredientRepository ingredients;
    private final StockMovementRepository movements;
    private final StockRecalculationService recalculation;
    private final CostCalculationService costs;
    private final UnitConversionService units;

    public ProductionService(ProductionRepository productions,
                             RecipeRepository recipes,
                             ProductRepository products,
                             IngredientRepository ingredients,
                             StockMovementRepository movements,
                             StockRecalculationService recalculation,
                             CostCalculationService costs,
                             UnitConversionService units) {
        this.productions = productions;
        this.recipes = recipes;
        this.products = products;
        this.ingredients = ingredients;
        this.movements = movements;
        this.recalculation = recalculation;
        this.costs = costs;
        this.units = units;
    }

    /** Linha já validada e calculada, pronta para gravar. */
    private record Line(Ingredient ingredient, BigDecimal planned, BigDecimal actual,
                        BigDecimal unitCost, BigDecimal totalCost) {
    }

    // ------------------------------------------------------------------ confirmação

    @Transactional
    public ProductionResponse confirm(ProductionConfirmRequest request) {
        // 1. Receita e produto
        Recipe recipe = recipes.findById(request.recipeId())
                .orElseThrow(() -> new NotFoundException("RECIPE_NOT_FOUND", "Receita não encontrada."));
        if (recipe.status() != RecipeStatus.ACTIVE) {
            throw new BusinessException("RECIPE_NOT_ACTIVE",
                    "A receita (versão " + recipe.version() + ") está arquivada. "
                            + "Produza com a versão ativa da receita.");
        }
        Product product = products.findById(recipe.productId())
                .orElseThrow(() -> new NotFoundException("PRODUCT_NOT_FOUND", "Produto não encontrado."));
        if (!product.active()) {
            throw new BusinessException("PRODUCT_INACTIVE",
                    "O produto \"" + product.name() + "\" está inativo. Ative-o para confirmar a produção.");
        }
        List<RecipeItem> recipeItems = recipes.findItems(recipe.id());
        if (recipeItems.isEmpty()) {
            throw new BusinessException("RECIPE_WITHOUT_ITEMS", "A receita não possui ingredientes.");
        }

        // 2. Cabeçalho (datas e quantidades)
        LocalDate today = LocalDate.now();
        LocalDate date = request.productionDate() != null ? request.productionDate() : today;
        if (date.isAfter(today)) {
            throw new BusinessException("PRODUCTION_DATE_IN_FUTURE",
                    "A data da produção não pode ser futura.");
        }
        BigDecimal requested = request.requestedQuantity();
        if (requested == null || requested.signum() <= 0) {
            throw new BusinessException("INVALID_QUANTITY",
                    "A quantidade solicitada deve ser maior que zero.");
        }
        BigDecimal produced = request.producedQuantity() != null ? request.producedQuantity() : requested;
        if (produced.signum() <= 0) {
            throw new BusinessException("INVALID_PRODUCED_QUANTITY",
                    "A quantidade produzida deve ser maior que zero.");
        }
        BigDecimal additional = request.additionalCosts() != null ? request.additionalCosts() : BigDecimal.ZERO;
        if (additional.signum() < 0) {
            throw new BusinessException("INVALID_QUANTITY", "Os custos adicionais não podem ser negativos.");
        }
        BigDecimal measuredWeight = request.measuredWeight();
        if (measuredWeight != null && measuredWeight.signum() <= 0) {
            throw new BusinessException("INVALID_QUANTITY", "O peso medido deve ser maior que zero.");
        }

        // 3. Consumo real informado (só o que difere do planejado)
        Map<Long, ProductionConfirmItemRequest> overrides = indexOverrides(request.items(), recipeItems);

        // 4. Linhas: planejado, real, custo do snapshot
        List<Line> lines = new ArrayList<>();
        for (RecipeItem item : recipeItems) {
            Ingredient ing = ingredients.findById(item.ingredientId())
                    .orElseThrow(() -> new NotFoundException("INGREDIENT_NOT_FOUND",
                            "Ingrediente não encontrado: " + item.ingredientName() + "."));
            BigDecimal planned = costs.scaledQuantity(item.quantityBase(), requested, recipe.yieldQuantity());
            BigDecimal actual = actualQuantity(ing, planned, overrides.get(ing.id()));
            BigDecimal unitCost = ing.currentAverageCost();
            BigDecimal totalCost = costs.stockValue(actual, unitCost);
            lines.add(new Line(ing, planned, actual, unitCost, totalCost));
        }

        // 5. Bloqueios por ingrediente (só quando a produção vai baixar o ingrediente)
        boolean consumesSomething = false;
        for (Line line : lines) {
            if (line.actual().signum() <= 0) {
                continue;
            }
            consumesSomething = true;
            Ingredient ing = line.ingredient();
            if (!ing.active()) {
                throw new BusinessException("INGREDIENT_INACTIVE",
                        "O ingrediente \"" + ing.name() + "\" está inativo.");
            }
            if (ing.currentAverageCost() == null || ing.currentAverageCost().signum() <= 0) {
                throw new BusinessException("INGREDIENT_WITHOUT_COST",
                        "O ingrediente \"" + ing.name() + "\" não tem custo médio. "
                                + "Registre uma compra dele antes de confirmar a produção.");
            }
        }
        if (!consumesSomething) {
            throw new BusinessException("INVALID_QUANTITY",
                    "Nenhum ingrediente foi consumido. Informe ao menos um consumo real maior que zero.");
        }

        // 6. Estoque (saldo atual e histórico, inclusive data retroativa) — ainda sem gravar nada
        for (Line line : lines) {
            if (line.actual().signum() <= 0) {
                continue;
            }
            Ingredient ing = line.ingredient();
            if (ing.currentStock().compareTo(line.actual()) < 0) {
                throw new BusinessException("INSUFFICIENT_STOCK",
                        "Estoque insuficiente de \"" + ing.name() + "\": necessário "
                                + show(line.actual(), ing.baseUnit()) + ", disponível "
                                + show(ing.currentStock(), ing.baseUnit()) + ".");
            }
            var simulation = recalculation.simulate(ing.id(),
                    List.of(movement(ing.id(), line.actual(), null, date, "Produção — " + product.name())));
            if (simulation.firstNegativeAt() != null) {
                throw new BusinessException("NEGATIVE_STOCK_IN_HISTORY",
                        StockRecalculationService.negativeStockMessage(simulation.firstNegativeAt()));
            }
        }

        // 7. Custos (snapshot): direct = soma das linhas já arredondadas a centavos
        BigDecimal direct = BigDecimal.ZERO;
        for (Line line : lines) {
            direct = direct.add(line.totalCost());
        }
        BigDecimal total = direct.add(additional);
        BigDecimal unitCost = costs.productionUnitCost(total, produced);

        // 8. Gravação
        Production header = new Production(null, product.id(), recipe.id(), recipe.version(),
                product.name(), recipe.yieldQuantity(), costs.scaleFactor(requested, recipe.yieldQuantity()),
                requested, produced, measuredWeight, ProductionStatus.CONFIRMED, date,
                direct, additional, total, unitCost, LocalDateTime.now());
        long productionId = productions.insert(header);

        for (Line line : lines) {
            Ingredient ing = line.ingredient();
            productions.insertItem(productionId, new ProductionItem(null, productionId, ing.id(),
                    ing.name(), ing.baseUnit(), line.planned(), line.actual(),
                    line.unitCost(), line.totalCost()));
        }

        for (Line line : lines) {
            if (line.actual().signum() <= 0) {
                continue;
            }
            Ingredient ing = line.ingredient();
            movements.insert(movement(ing.id(), line.actual(), productionId, date,
                    "Produção #" + productionId + " — " + product.name()));
            recalculation.apply(ing.id());
        }

        return toResponse(productions.findById(productionId).orElseThrow());
    }

    // ------------------------------------------------------------------ consultas

    public List<ProductionSummaryResponse> list(LocalDate from, LocalDate to, Long productId,
                                                ProductionStatus status, Integer limit) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException("INVALID_PERIOD", "A data inicial não pode ser posterior à final.");
        }
        int effective = limit == null ? DEFAULT_LIMIT : Math.max(1, Math.min(limit, MAX_LIMIT));
        return productions.search(from, to, productId, status, effective).stream()
                .map(ProductionSummaryResponse::from)
                .toList();
    }

    public ProductionResponse findById(long id) {
        return toResponse(productions.findById(id)
                .orElseThrow(() -> new NotFoundException("PRODUCTION_NOT_FOUND", "Produção não encontrada.")));
    }

    // ------------------------------------------------------------------ auxiliares

    private ProductionResponse toResponse(Production p) {
        List<ProductionItemResponse> items = productions.findItems(p.id()).stream()
                .map(ProductionItemResponse::from)
                .toList();
        List<Long> movementIds = movements.findBySource(SourceType.PRODUCTION, p.id()).stream()
                .map(StockMovement::id)
                .toList();
        return ProductionResponse.from(p, items, movementIds);
    }

    private Map<Long, ProductionConfirmItemRequest> indexOverrides(List<ProductionConfirmItemRequest> items,
                                                                  List<RecipeItem> recipeItems) {
        Map<Long, ProductionConfirmItemRequest> map = new HashMap<>();
        if (items == null) {
            return map;
        }
        Set<Long> inRecipe = new HashSet<>();
        for (RecipeItem ri : recipeItems) {
            inRecipe.add(ri.ingredientId());
        }
        for (ProductionConfirmItemRequest o : items) {
            if (!inRecipe.contains(o.ingredientId())) {
                throw new BusinessException("INGREDIENT_NOT_IN_RECIPE",
                        "O ingrediente informado não faz parte da receita desta produção.");
            }
            if (map.put(o.ingredientId(), o) != null) {
                throw new BusinessException("DUPLICATE_PRODUCTION_ITEM",
                        "O mesmo ingrediente foi informado mais de uma vez no consumo real.");
            }
        }
        return map;
    }

    /**
     * Consumo real em unidade-base. Sem override = planejado. Ingrediente em UN sem fração
     * exige real inteiro, mesmo que o planejado tenha fração (decisão do M5).
     */
    private BigDecimal actualQuantity(Ingredient ing, BigDecimal planned, ProductionConfirmItemRequest override) {
        BigDecimal actual;
        if (override == null) {
            actual = planned;
        } else {
            if (override.actualQuantity() == null || override.actualQuantity().signum() < 0) {
                throw new BusinessException("INVALID_QUANTITY",
                        "O consumo real de \"" + ing.name() + "\" não pode ser negativo.");
            }
            actual = units.toBase(override.actualQuantity(), override.unit(), ing.baseUnit());
        }
        actual = clean(actual);
        if (actual.signum() > 0) {
            if (ing.baseUnit() == Unit.UN && !ing.allowFraction() && actual.remainder(BigDecimal.ONE).signum() != 0) {
                throw new BusinessException("INVALID_QUANTITY",
                        "Informe o consumo real de \"" + ing.name() + "\" em unidades inteiras "
                                + "(planejado: " + show(planned, ing.baseUnit()) + ").");
            }
            units.validateQuantity(actual, ing.baseUnit(), ing.allowFraction());
        }
        return actual;
    }

    private StockMovement movement(long ingredientId, BigDecimal quantity, Long productionId,
                                   LocalDate date, String reason) {
        return new StockMovement(null, ingredientId, MovementType.PRODUCTION, quantity.negate(),
                SourceType.PRODUCTION, productionId, date.atStartOfDay(), reason, LocalDateTime.now());
    }

    /** Remove zeros à direita sem deixar escala negativa (evita 2E+3). */
    private static BigDecimal clean(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }

    private static String show(BigDecimal value, Unit baseUnit) {
        return clean(value).toPlainString() + " " + baseUnit.name().toLowerCase();
    }
}
