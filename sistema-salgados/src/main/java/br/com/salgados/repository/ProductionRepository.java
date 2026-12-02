package br.com.salgados.repository;

import br.com.salgados.domain.enums.ProductionStatus;
import br.com.salgados.domain.enums.Unit;
import br.com.salgados.domain.model.Production;
import br.com.salgados.domain.model.ProductionItem;
import br.com.salgados.util.Decimals;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
public class ProductionRepository {

    private static final RowMapper<Production> PRODUCTION_MAPPER = (rs, i) -> new Production(
            rs.getLong("id"),
            rs.getLong("product_id"),
            rs.getLong("recipe_id"),
            rs.getInt("recipe_version"),
            rs.getString("product_name_snapshot"),
            Decimals.fromDb(rs.getString("recipe_yield_snapshot")),
            Decimals.fromDb(rs.getString("scale_factor")),
            Decimals.fromDb(rs.getString("requested_quantity")),
            Decimals.fromDb(rs.getString("produced_quantity")),
            nullableDecimal(rs.getString("measured_weight")),
            ProductionStatus.valueOf(rs.getString("status")),
            LocalDate.parse(rs.getString("production_date")),
            Decimals.fromDb(rs.getString("direct_cost")),
            Decimals.fromDb(rs.getString("additional_costs")),
            Decimals.fromDb(rs.getString("total_cost")),
            Decimals.fromDb(rs.getString("unit_cost")),
            LocalDateTime.parse(rs.getString("created_at")));

    private static final RowMapper<ProductionItem> ITEM_MAPPER = (rs, i) -> new ProductionItem(
            rs.getLong("id"),
            rs.getLong("production_id"),
            rs.getLong("ingredient_id"),
            rs.getString("ingredient_name_snapshot"),
            Unit.valueOf(rs.getString("base_unit_snapshot")),
            Decimals.fromDb(rs.getString("planned_quantity")),
            Decimals.fromDb(rs.getString("actual_quantity")),
            Decimals.fromDb(rs.getString("unit_cost_snapshot")),
            Decimals.fromDb(rs.getString("total_cost_snapshot")));

    private final JdbcTemplate jdbc;

    public ProductionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static BigDecimal nullableDecimal(String value) {
        return value == null ? null : Decimals.fromDb(value);
    }

    private static String nullableDb(BigDecimal value) {
        return value == null ? null : Decimals.toDb(value);
    }

    public long insert(Production p) {
        String sql = """
                INSERT INTO production (product_id, recipe_id, recipe_version, product_name_snapshot,
                    recipe_yield_snapshot, scale_factor, requested_quantity, produced_quantity,
                    measured_weight, status, production_date, direct_cost, additional_costs,
                    total_cost, unit_cost, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, p.productId());
            ps.setLong(2, p.recipeId());
            ps.setInt(3, p.recipeVersion());
            ps.setString(4, p.productNameSnapshot());
            ps.setString(5, Decimals.toDb(p.recipeYieldSnapshot()));
            ps.setString(6, Decimals.toDb(p.scaleFactor()));
            ps.setString(7, Decimals.toDb(p.requestedQuantity()));
            ps.setString(8, Decimals.toDb(p.producedQuantity()));
            ps.setString(9, nullableDb(p.measuredWeight()));
            ps.setString(10, p.status().name());
            ps.setString(11, p.productionDate().toString());
            ps.setString(12, Decimals.toDb(p.directCost()));
            ps.setString(13, Decimals.toDb(p.additionalCosts()));
            ps.setString(14, Decimals.toDb(p.totalCost()));
            ps.setString(15, Decimals.toDb(p.unitCost()));
            ps.setString(16, p.createdAt().toString());
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    public void insertItem(long productionId, ProductionItem item) {
        jdbc.update("""
                INSERT INTO production_item (production_id, ingredient_id, ingredient_name_snapshot,
                    base_unit_snapshot, planned_quantity, actual_quantity, unit_cost_snapshot,
                    total_cost_snapshot)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                productionId,
                item.ingredientId(),
                item.ingredientNameSnapshot(),
                item.baseUnitSnapshot().name(),
                Decimals.toDb(item.plannedQuantity()),
                Decimals.toDb(item.actualQuantity()),
                Decimals.toDb(item.unitCostSnapshot()),
                Decimals.toDb(item.totalCostSnapshot()));
    }

    public Optional<Production> findById(long id) {
        return jdbc.query("SELECT * FROM production WHERE id = ?", PRODUCTION_MAPPER, id)
                .stream().findFirst();
    }

    public List<ProductionItem> findItems(long productionId) {
        return jdbc.query("SELECT * FROM production_item WHERE production_id = ? ORDER BY id",
                ITEM_MAPPER, productionId);
    }

    /** Mais recentes primeiro (data, depois id). Datas comparadas em ISO-8601 (texto). */
    public List<Production> search(LocalDate from, LocalDate to, Long productId,
                                   ProductionStatus status, int limit) {
        StringBuilder sql = new StringBuilder("SELECT * FROM production WHERE 1 = 1");
        List<Object> params = new ArrayList<>();
        if (from != null) {
            sql.append(" AND production_date >= ?");
            params.add(from.toString());
        }
        if (to != null) {
            sql.append(" AND production_date <= ?");
            params.add(to.toString());
        }
        if (productId != null) {
            sql.append(" AND product_id = ?");
            params.add(productId);
        }
        if (status != null) {
            sql.append(" AND status = ?");
            params.add(status.name());
        }
        sql.append(" ORDER BY production_date DESC, id DESC LIMIT ?");
        params.add(limit);
        return jdbc.query(sql.toString(), PRODUCTION_MAPPER, params.toArray());
    }
}
