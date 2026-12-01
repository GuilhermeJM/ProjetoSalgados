package br.com.salgados.domain.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;

import br.com.salgados.domain.enums.RecipeStatus;
import br.com.salgados.domain.enums.Unit;
import br.com.salgados.domain.model.Ingredient;
import br.com.salgados.domain.model.Product;
import br.com.salgados.domain.model.Recipe;
import br.com.salgados.domain.model.RecipeItem;
import br.com.salgados.dto.request.ProductionSimulationRequest;
import br.com.salgados.dto.response.ProductionSimulationResponse;
import br.com.salgados.dto.response.ProductionSimulationResponse.Warning;
import br.com.salgados.dto.response.SimulationItemResponse;
import br.com.salgados.exception.BusinessException;
import br.com.salgados.exception.NotFoundException;
import br.com.salgados.repository.AppSettingRepository;
import br.com.salgados.repository.IngredientRepository;
import br.com.salgados.repository.ProductRepository;
import br.com.salgados.repository.RecipeRepository;

/**
 * Simulação de produção (M4). SOMENTE LEITURA: não insere, não atualiza, não gera movimento.
 * Sem @Transactional de propósito (não há escrita; e readOnly quebra o driver do SQLite).
 */
@Service
public class ProductionCalculatorService {

    static final String MARGIN_KEY = "target_margin_percent";
    static final BigDecimal DEFAULT_MARGIN_PERCENT = new BigDecimal("30");

    private final RecipeRepository recipes;
    private final ProductRepository products;
    private final IngredientRepository ingredients;
    private final AppSettingRepository settings;
    private final CostCalculationService costs;

    public ProductionCalculatorService(RecipeRepository recipes,
                                       ProductRepository products,
                                       IngredientRepository ingredients,
                                       AppSettingRepository settings,
                                       CostCalculationService costs) {
        this.recipes = recipes;
        this.products = products;
        this.ingredients = ingredients;
        this.settings = settings;
        this.costs = costs;
    }

    public ProductionSimulationResponse simulate(ProductionSimulationRequest request) {
        Recipe recipe = recipes.findById(request.recipeId())
                .orElseThrow(() -> new NotFoundException("RECIPE_NOT_FOUND", "Receita não encontrada."));
        Product product = products.findById(recipe.productId())
                .orElseThrow(() -> new NotFoundException("PRODUCT_NOT_FOUND", "Produto não encontrado."));
        List<RecipeItem> recipeItems = recipes.findItems(recipe.id());
        if (recipeItems.isEmpty()) {
            throw new BusinessException("RECIPE_WITHOUT_ITEMS", "A receita não possui ingredientes.");
        }

        BigDecimal desired = request.desiredQuantity();
        BigDecimal yield = recipe.yieldQuantity();
        boolean includePrice = Boolean.TRUE.equals(request.includeSuggestedPrice());
        BigDecimal margin = resolveMargin(request.marginPercent(), includePrice);

        List<Warning> warnings = new ArrayList<>();
        if (recipe.status() == RecipeStatus.ARCHIVED) {
            warnings.add(new Warning("RECIPE_ARCHIVED",
                    "Esta é a versão " + recipe.version() + " da receita, que está arquivada. "
                            + "A produção só poderá ser confirmada com a receita ativa."));
        }
        if (!product.active()) {
            warnings.add(new Warning("PRODUCT_INACTIVE", "O produto \"" + product.name() + "\" está inativo."));
        }

        BigDecimal scale = costs.scaleFactor(desired, yield);
        List<SimulationItemResponse> lines = new ArrayList<>();
        BigDecimal directCost = BigDecimal.ZERO.setScale(2);
        boolean allSufficient = true;

        for (RecipeItem item : recipeItems) {
            Ingredient ing = ingredients.findById(item.ingredientId())
                    .orElseThrow(() -> new NotFoundException("INGREDIENT_NOT_FOUND",
                            "Ingrediente da receita não encontrado."));

            BigDecimal required = costs.scaledQuantity(item.quantityBase(), desired, yield);
            BigDecimal available = ing.currentStock();
            boolean sufficient = available.compareTo(required) >= 0;
            BigDecimal shortfall = required.subtract(available).max(BigDecimal.ZERO);
            BigDecimal lineCost = costs.stockValue(required, ing.currentAverageCost());

            directCost = directCost.add(lineCost);
            allSufficient &= sufficient;

            if (!ing.active()) {
                warnings.add(new Warning("INGREDIENT_INACTIVE",
                        "O ingrediente \"" + ing.name() + "\" está inativo."));
            }
            if (ing.currentAverageCost().signum() == 0) {
                warnings.add(new Warning("INGREDIENT_WITHOUT_COST",
                        "O ingrediente \"" + ing.name() + "\" não tem custo médio (nunca foi comprado). "
                                + "Ele entrou com custo R$ 0,00 e o custo total está subestimado."));
            }
            if (ing.baseUnit() == Unit.UN && !ing.allowFraction() && hasFraction(required)) {
                warnings.add(new Warning("FRACTIONAL_QUANTITY",
                        "O ingrediente \"" + ing.name() + "\" pede " + plain(required)
                                + " un nesta escala, mas não aceita fração."));
            }

            lines.add(new SimulationItemResponse(
                    ing.id(), ing.name(), ing.baseUnit(),
                    clean(required), clean(available), clean(shortfall),
                    clean(ing.currentAverageCost()), lineCost,
                    sufficient, ing.active()));
        }

        BigDecimal additional = request.additionalCosts() == null
                ? BigDecimal.ZERO.setScale(2)
                : request.additionalCosts().setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalCost = directCost.add(additional);
        BigDecimal unitCostShown = costs.productionUnitCost(totalCost, desired);

        // O preço usa o custo unitário em precisão total (não o de 4 casas) para a margem nunca ficar abaixo da meta.
        BigDecimal suggested = includePrice
                ? costs.suggestedPrice(costs.unitCost(totalCost, desired), margin)
                : null;

        BigDecimal weight = product.unitWeight() == null ? null : clean(desired.multiply(product.unitWeight()));

        return new ProductionSimulationResponse(
                recipe.id(), product.id(), product.name(),
                recipe.version(), recipe.status(),
                clean(yield), clean(desired), clean(scale), weight,
                lines, directCost, additional, totalCost, unitCostShown,
                includePrice ? clean(margin) : null, suggested,
                allSufficient, warnings);
    }

    private BigDecimal resolveMargin(BigDecimal requested, boolean includePrice) {
        BigDecimal margin = requested;
        if (margin == null && includePrice) {
            margin = settingMargin();
        }
        if (margin != null) {
            costs.validateMargin(margin); // T-09: INVALID_MARGIN
        }
        return margin;
    }

    private BigDecimal settingMargin() {
        return settings.find(MARGIN_KEY)
                .map(v -> {
                    try {
                        return new BigDecimal(v.trim());
                    } catch (NumberFormatException e) {
                        throw new BusinessException("INVALID_MARGIN",
                                "A margem-alvo configurada no sistema é inválida.");
                    }
                })
                .orElse(DEFAULT_MARGIN_PERCENT);
    }

    private static boolean hasFraction(BigDecimal v) {
        return v.stripTrailingZeros().scale() > 0;
    }

    private static String plain(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    /** Tira zeros à direita sem cair em notação científica (4E+3). */
    private static BigDecimal clean(BigDecimal v) {
        BigDecimal s = v.stripTrailingZeros();
        return s.scale() < 0 ? s.setScale(0) : s;
    }
}