// Diálogo de revisão final + confirmação da produção (M5).
// Chamado por pages/production.js depois de uma simulação atual (não .stale).
// O frontend só coleta e formata: planejado, custos e validações vêm do servidor.
import { api } from '../api.js';
import { esc, toast, parseDecimal, openFormDialog, confirmDialog } from '../ui.js';
import { formatQuantity, formatCurrency, unitLabel } from '../format.js';

const BASE = '/api'; // ajuste aqui se o api.js já prefixar '/api'

// Unidades aceitas por unidade-base (mesma conversão de compra/ajuste no servidor).
const UNIT_OPTIONS = { G: ['G', 'KG'], ML: ['ML', 'L'], UN: ['UN'] };

// ---- normalização da resposta da simulação (único ponto a mexer se o DTO mudar)
function normSimulation(sim) {
  return {
    recipeId: sim.recipeId,
    product: sim.product,
    recipeVersion: sim.recipeVersion,
    desiredQuantity: Number(sim.desiredQuantity),
    additionalCosts: Number(sim.additionalCosts || 0),
    items: (sim.ingredients || []).map((i) => ({
      ingredientId: i.ingredientId,
      name: i.ingredient,
      baseUnit: i.baseUnit,
      planned: Number(i.requiredQuantity),
      available: Number(i.availableQuantity),
    })),
  };
}

function todayIso() {
  const d = new Date();
  const p = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
}

function fmtDate(iso) {
  const [y, m, d] = iso.split('-');
  return `${d}/${m}/${y}`;
}

// Número para exibir em campo (vírgula decimal, sem milhar) — compatível com parseDecimal.
function fieldNumber(n) {
  return Number(n).toLocaleString('pt-BR', { useGrouping: false, maximumFractionDigits: 10 });
}

function rowHtml(item, idx) {
  const opts = (UNIT_OPTIONS[item.baseUnit] || [item.baseUnit])
    .map((u) => `<option value="${u}">${esc(unitLabel(u))}</option>`)
    .join('');
  const fractionalUn = item.baseUnit === 'UN' && !Number.isInteger(item.planned);
  return `
    <tr data-row="${idx}">
      <td>${esc(item.name)}
        ${fractionalUn ? '<div class="hint">Planejado fracionado: informe o consumo real em unidades inteiras.</div>' : ''}
      </td>
      <td class="num">${esc(formatQuantity(item.planned, item.baseUnit))}</td>
      <td class="num">${esc(formatQuantity(item.available, item.baseUnit))}</td>
      <td>
        <div class="input-group">
          <input type="text" inputmode="decimal" class="pc-actual" value="${esc(fieldNumber(item.planned))}"
                 aria-label="Consumo real de ${esc(item.name)}">
          <select class="pc-unit" aria-label="Unidade de ${esc(item.name)}">${opts}</select>
        </div>
        <div class="field-error pc-row-error" data-error-for="_row${idx}"></div>
      </td>
    </tr>`;
}

export function openConfirmProduction(simulation) {
  const sim = normSimulation(simulation);

  const bodyHtml = `
    <div id="pc-root">
      <p class="hint pconf-note">
        Confira o que foi realmente produzido e consumido. O custo de cada ingrediente será o
        <strong>custo médio atual</strong>, congelado no histórico no momento da confirmação
        (mesmo em data retroativa).
      </p>
      <div class="pconf-grid">
        <div class="field">
          <label for="pc-date">Data da produção</label>
          <input id="pc-date" type="date" value="${todayIso()}" max="${todayIso()}">
          <div class="field-error" data-error-for="productionDate"></div>
        </div>
        <div class="field">
          <label for="pc-produced">Quantidade produzida (un)</label>
          <input id="pc-produced" type="text" inputmode="decimal" value="${esc(fieldNumber(sim.desiredQuantity))}">
          <div class="field-error" data-error-for="producedQuantity"></div>
        </div>
        <div class="field">
          <label for="pc-weight">Peso medido (g, opcional)</label>
          <input id="pc-weight" type="text" inputmode="decimal" placeholder="Não informado">
          <div class="field-error" data-error-for="measuredWeight"></div>
        </div>
        <div class="field">
          <label for="pc-additional">Custos adicionais (R$)</label>
          <input id="pc-additional" type="text" inputmode="decimal" value="${esc(fieldNumber(sim.additionalCosts))}">
          <div class="field-error" data-error-for="additionalCosts"></div>
        </div>
      </div>
      <h3 class="section-title">Consumo de ingredientes</h3>
      <div class="pconf-table">
        <table>
          <thead>
            <tr><th>Ingrediente</th><th class="num">Planejado</th><th class="num">Em estoque</th><th>Consumo real</th></tr>
          </thead>
          <tbody>${sim.items.map(rowHtml).join('')}</tbody>
        </table>
      </div>
      <p class="hint">Se o consumo real for diferente do planejado, o estoque baixa pelo valor real.</p>
    </div>`;

  return openFormDialog({
    title: `Confirmar produção — ${sim.product} (receita v${sim.recipeVersion})`,
    submitLabel: 'Revisar e confirmar',
    wide: true,
    bodyHtml,
    onSubmit: async () => {
      const root = document.getElementById('pc-root');
      const date = root.querySelector('#pc-date').value || todayIso();
      const produced = parseDecimal(root.querySelector('#pc-produced').value);
      const weight = parseDecimal(root.querySelector('#pc-weight').value);
      const additional = parseDecimal(root.querySelector('#pc-additional').value);
      if ([produced, weight, additional].some((v) => Number.isNaN(v))) {
        throw new Error('Há um número inválido no formulário. Confira os campos e tente de novo.');
      }

      // Só envia os ingredientes cujo real difere do planejado (os demais = planejado exato).
      const items = [];
      const sentRows = [];
      const summary = [];
      root.querySelectorAll('tbody tr').forEach((tr) => {
        const idx = Number(tr.dataset.row);
        const item = sim.items[idx];
        const typed = tr.querySelector('.pc-actual').value;
        const unit = tr.querySelector('.pc-unit').value;
        const value = parseDecimal(typed);
        if (value === null || Number.isNaN(value) || value < 0) {
          throw new Error(`Consumo real inválido para "${item.name}". Use 0 se não foi usado.`);
        }
        const changed = value !== item.planned || unit !== item.baseUnit;
        if (changed) {
          items.push({ ingredientId: item.ingredientId, actualQuantity: value, unit });
          sentRows.push(tr);
        }
        if (value > 0) {
          summary.push(changed
            ? `${item.name} ${typed.trim()} ${unitLabel(unit)}`
            : `${item.name} ${formatQuantity(item.planned, item.baseUnit)}`);
        }
      });

      // Erros "items[k].campo" da API apontam para a linha certa na tela.
      root.querySelectorAll('.pc-row-error').forEach((el, i) => { el.dataset.errorFor = `_row${i}`; });
      sentRows.forEach((tr, k) => {
        const el = tr.querySelector('.pc-row-error');
        el.dataset.errorFor = `items[${k}].actualQuantity`;
      });

      const producedText = produced === null ? sim.desiredQuantity : produced;
      const ok = await confirmDialog({
        title: 'Confirmar produção?',
        message:
          `Serão baixados do estoque: ${summary.join('; ') || 'nenhum ingrediente'}. ` +
          `Produção de ${producedText} un em ${fmtDate(date)}, custos adicionais de ` +
          `${formatCurrency(additional === null ? 0 : additional)}. ` +
          'O registro vai para o histórico com os custos de hoje e não poderá ser editado.',
        confirmLabel: 'Confirmar produção',
      });
      if (!ok) {
        // mantém o diálogo de revisão aberto para o usuário ajustar
        throw new Error('Produção não confirmada. Nada foi baixado do estoque.');
      }

      const body = {
        recipeId: sim.recipeId,
        requestedQuantity: sim.desiredQuantity,
        producedQuantity: produced,
        productionDate: date,
        measuredWeight: weight,
        additionalCosts: additional === null ? 0 : additional,
        items,
      };
      const created = await api('POST', `${BASE}/productions`, body);
      toast('Produção confirmada e registrada no histórico.', 'success');
      location.hash = `#/historico/${created.id}`;
    },
  });
}
