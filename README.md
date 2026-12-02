# 🥟 Sistema de Gestão de Produção de Salgados

> Aplicação web local para gerenciar ingredientes, produtos, receitas, compras, estoque e produção de salgados.

**Status:** 🚧 Em desenvolvimento  
**Escopo:** uso individual, com execução local no computador do responsável  
**Backend:** Java 25 + Spring Boot 4.1.2  
**Frontend:** HTML, CSS e JavaScript  
**Banco de dados:** SQLite

---

## 📌 Sobre o projeto

O **Sistema de Gestão de Produção de Salgados** é uma aplicação desenvolvida para centralizar os processos operacionais de uma pequena produção de salgados.

O sistema permite cadastrar ingredientes e produtos, criar versões de receitas, registrar compras, acompanhar movimentações de estoque, simular produções e confirmar lotes fabricados. As operações ficam armazenadas em um banco SQLite local, permitindo consultar o histórico de compras, consumo e produção.

A aplicação foi pensada para um único responsável. O backend e o banco de dados ficam no computador que executa o sistema, enquanto a interface é utilizada pelo navegador.

O objetivo é substituir controles manuais e planilhas dispersas por um fluxo integrado, com regras de negócio centralizadas em Java e preservação dos dados operacionais.

## 🎯 Objetivos

- Centralizar o cadastro de ingredientes e produtos.
- Manter receitas com controle de versões.
- Registrar compras e atualizar o custo médio dos ingredientes.
- Controlar saldo, entradas, saídas, perdas e ajustes de estoque.
- Calcular quantidades necessárias para diferentes volumes de produção.
- Estimar peso, custo total, custo unitário e preço sugerido.
- Confirmar produções e registrar o consumo efetivo de ingredientes.
- Preservar os valores utilizados em produções anteriores.
- Consultar o histórico de compras, movimentações e produções.

---

## ✅ Estado atual do desenvolvimento

O projeto já ultrapassou a etapa inicial de cadastros. A versão presente no repositório contém implementações dos principais fluxos de **M0 a M5**: cadastros, receitas, compras, estoque, simulação de produção e confirmação de produção com histórico.

### Funcionalidades implementadas

| Módulo | Situação | O que está disponível |
|---|---|---|
| Ingredientes | ✅ Implementado | Cadastro, edição, listagem, pesquisa, filtros, ativação/inativação, unidade-base e estoque mínimo. |
| Produtos | ✅ Implementado | Cadastro, edição, listagem, pesquisa, filtros, ativação/inativação e peso unitário opcional. |
| Receitas | ✅ Implementado | Composição por ingredientes, rendimento e criação de novas versões; a versão anterior é arquivada. |
| Compras | ✅ Implementado | Registro e consulta de compras, itens, quantidades e valores. |
| Estoque | ✅ Implementado | Consulta de saldo, extrato de movimentações, ajustes, registro de perdas e conciliação. |
| Simulação de produção | ✅ Implementado | Escalonamento da receita, cálculo de ingredientes, disponibilidade, custos, peso estimado e preço sugerido. A simulação não movimenta o estoque. |
| Confirmação de produção | ✅ Implementado | Registro transacional da produção, consumo de ingredientes e snapshots dos valores utilizados. |
| Histórico de produção | ✅ Implementado | Consulta de produções registradas, com filtros e visualização dos detalhes. |

### Áreas ainda não implementadas

As opções abaixo já aparecem na navegação do frontend, mas continuam como áreas reservadas para etapas futuras:

- **Painel:** indicadores e resumo geral da operação.
- **Relatórios:** consultas consolidadas de custos, produção e consumo.
- **Configurações:** tela para administrar preferências do sistema, como a margem-alvo.
- **Backup e restauração:** ainda não há fluxo completo de backup/restauração exposto pela aplicação.
- **Acesso pela rede local:** a configuração atual aceita conexões somente pelo próprio computador.
- **Testes automatizados de interface:** a suíte atual é focada no backend; ainda não há testes end-to-end do navegador.

> A presença de uma opção no menu não significa que o módulo esteja pronto. Painel, Relatórios e Configurações exibem uma indicação de que serão construídos em uma próxima etapa.

---

## 🛠️ Tecnologias utilizadas

| Tecnologia | Responsabilidade |
|---|---|
| Java 25 | Linguagem principal e regras de negócio |
| Spring Boot 4.1.2 | Inicialização e estrutura do backend web |
| Spring Web MVC | Controllers e endpoints HTTP |
| Spring JDBC / `JdbcTemplate` | Acesso ao banco relacional |
| SQLite | Persistência local dos dados |
| SQLite JDBC | Driver de conexão com SQLite |
| Jakarta Bean Validation | Validação dos dados recebidos pela API |
| HTML5 | Estrutura da interface |
| CSS3 | Estilização da interface |
| JavaScript ES Modules | Interatividade e chamadas à API |
| Maven Wrapper | Build, execução e testes |
| JUnit 5 / Spring Boot Test | Testes unitários e de integração |
| Git | Controle de versão |

**Observação:** a persistência é implementada com SQL e `JdbcTemplate`. O projeto não utiliza Spring Data JPA/Hibernate.

---

## 🧱 Arquitetura

A aplicação utiliza uma arquitetura de **monólito modular**. O frontend é servido pelo próprio Spring Boot e se comunica com o backend por uma API REST na mesma origem.

```text
NAVEGADOR
   │
   ├── HTML
   ├── CSS
   └── JavaScript (ES Modules)
          │
          │ HTTP / JSON
          ▼
SPRING BOOT
   │
   ├── Controllers  → recebem as requisições HTTP
   ├── Services     → aplicam as regras de negócio
   ├── Repositories → executam SQL por JdbcTemplate
   ├── DTOs         → definem os dados de entrada e saída
   └── Exceptions   → padronizam os erros da API
          │
          ▼
       SQLite
```

### Organização das camadas

| Camada | Responsabilidade |
|---|---|
| `controller` | Receber requisições e devolver respostas HTTP. |
| `domain/model` | Representar os conceitos centrais do negócio. |
| `domain/service` | Concentrar regras de negócio e operações. |
| `domain/enums` | Definir valores controlados, como unidades e tipos de movimentação. |
| `repository` | Consultar e persistir dados utilizando SQL/JDBC. |
| `dto/request` | Modelar os dados recebidos pela API. |
| `dto/response` | Modelar os dados devolvidos pela API. |
| `exception` | Tratar erros de negócio, conflitos e recursos inexistentes. |
| `config` | Configurações e verificações de inicialização. |
| `util` | Funções auxiliares compartilhadas. |

### Serviços de domínio existentes

- `IngredientService`: cadastro e gerenciamento de ingredientes.
- `ProductService`: cadastro e gerenciamento de produtos.
- `RecipeService`: criação e consulta de versões de receitas.
- `PurchaseService`: registro de compras e integração com as movimentações de estoque.
- `StockService`: saldo, ajustes, perdas, extrato e conciliação de estoque.
- `StockRecalculationService`: recálculo do saldo e do custo médio a partir do extrato de movimentações.
- `UnitConversionService`: conversão e validação de unidades.
- `CostCalculationService`: cálculos de custos, margem e preço sugerido.
- `ProductionCalculatorService`: simulação de produção sem gravação ou movimentação de estoque.
- `ProductionService`: confirmação transacional da produção e registro do histórico.

---

## 🧾 Módulos e regras de negócio

### 1. Ingredientes

Cada ingrediente possui nome, categoria, unidade-base, quantidade mínima, saldo, custo médio, estado ativo/inativo e indicação de permissão de quantidade fracionária.

Unidades-base aceitas:

- `G`: grama.
- `ML`: mililitro.
- `UN`: unidade.

As quantidades de massa, volume e contagem são tratadas em dimensões distintas. Não há conversão automática entre massa e volume sem uma regra de densidade específica.

### 2. Produtos e receitas

Um produto pode possuir várias versões de receita. Cada versão registra o rendimento e a composição de ingredientes.

Ao criar uma nova versão, a versão ativa anterior é arquivada. Isso permite manter a referência à composição utilizada nas produções anteriores.

### 3. Compras e custo médio

Uma compra registra data, observações e uma lista de itens. Cada item contém ingrediente, quantidade adquirida e valor total pago.

O custo médio ponderado é recalculado com base no saldo e no custo anteriores, somados à quantidade e ao valor da nova compra:

```text
Novo custo médio =
  (saldo anterior × custo médio anterior + valor da compra)
  / (saldo anterior + quantidade comprada)
```

As quantidades são convertidas para a unidade-base do ingrediente antes de serem persistidas.

### 4. Estoque

O estoque é acompanhado por um extrato de movimentações. Os tipos presentes no modelo incluem:

- `PURCHASE`: entrada originada por compra.
- `PRODUCTION`: saída originada por produção.
- `ADJUSTMENT`: ajuste manual.
- `LOSS`: perda ou desperdício.
- `REVERSAL`: movimentação compensatória.

A aplicação disponibiliza consulta de saldo, consulta de movimentações, ajuste, registro de perdas e conciliação entre o saldo armazenado e o extrato.

### 5. Simulação de produção

A simulação utiliza a receita selecionada e a quantidade desejada para calcular o fator de escala e as quantidades necessárias de cada ingrediente.

Também apresenta disponibilidade, eventual falta de ingredientes, custo direto, custos adicionais, custo total, custo por unidade e, quando solicitado, preço sugerido.

A simulação é somente leitura: **não grava uma produção e não altera o estoque**.

Quando o produto possui peso unitário cadastrado, a simulação também estima o peso total a partir da quantidade desejada.

### 6. Confirmação e histórico da produção

A confirmação é uma operação transacional: os registros da produção, os itens consumidos e as movimentações de estoque são persistidos como uma única operação de negócio.

A produção armazena snapshots, incluindo nome do produto, versão e rendimento da receita, quantidades, custos e informações dos ingredientes utilizados. Assim, mudanças futuras nos cadastros não devem reescrever o custo histórico já registrado.

O fluxo atual registra produções confirmadas. O estado `DRAFT` existe no schema como possibilidade futura, mas não faz parte do fluxo implementado.

---

## 🗄️ Banco de dados

O banco utilizado é SQLite. O schema atual contém as seguintes tabelas:

| Tabela | Finalidade |
|---|---|
| `ingredient` | Ingredientes, unidades, saldo e custo médio. |
| `product` | Produtos fabricados. |
| `recipe` | Versões de receitas e rendimento. |
| `recipe_item` | Ingredientes e quantidades de cada receita. |
| `purchase` | Cabeçalho das compras. |
| `purchase_item` | Itens e valores das compras. |
| `production` | Dados e snapshots de cada produção. |
| `production_item` | Ingredientes, quantidades e custos congelados na produção. |
| `stock_movement` | Extrato de entradas e saídas do estoque. |
| `app_setting` | Configurações internas persistidas. |

### Localização do banco

O banco não fica dentro do diretório do código-fonte. Com a configuração atual, o caminho é:

```text
~/SistemaSalgados/data/empresa.db
```

O diretório é resolvido a partir do diretório pessoal do usuário que inicia a aplicação.

### Inicialização e integridade

O arquivo `src/main/resources/schema.sql` é executado na inicialização. As tabelas são declaradas com `CREATE TABLE IF NOT EXISTS`, e a configuração atual habilita as chaves estrangeiras do SQLite.

A aplicação também executa uma verificação de integridade do banco ao iniciar (`PRAGMA integrity_check`) e confirma que as chaves estrangeiras estão habilitadas.

**Limitação conhecida:** o projeto ainda não utiliza uma ferramenta de migração versionada de schema. Alterações futuras na estrutura do banco devem ser feitas com cuidado para preservar os dados já existentes.

---

## 🔌 API REST disponível

Os principais endpoints presentes nos controllers atuais são:

### Ingredientes — `/api/ingredients`

| Método | Rota | Finalidade |
|---|---|---|
| `GET` | `/api/ingredients` | Listar com filtros opcionais `search`, `category` e `active`. |
| `GET` | `/api/ingredients/{id}` | Consultar um ingrediente. |
| `POST` | `/api/ingredients` | Cadastrar ingrediente. |
| `PUT` | `/api/ingredients/{id}` | Atualizar ingrediente. |
| `PATCH` | `/api/ingredients/{id}/status` | Ativar ou inativar ingrediente. |

### Produtos — `/api/products`

| Método | Rota | Finalidade |
|---|---|---|
| `GET` | `/api/products` | Listar com filtros opcionais `search`, `category` e `active`. |
| `GET` | `/api/products/{id}` | Consultar um produto. |
| `POST` | `/api/products` | Cadastrar produto. |
| `PUT` | `/api/products/{id}` | Atualizar produto. |
| `PATCH` | `/api/products/{id}/status` | Ativar ou inativar produto. |

### Receitas

| Método | Rota | Finalidade |
|---|---|---|
| `GET` | `/api/products/{productId}/recipes` | Listar versões de receita de um produto. |
| `POST` | `/api/products/{productId}/recipes` | Criar uma nova versão de receita. |
| `GET` | `/api/recipes/{id}` | Consultar uma receita. |

### Compras — `/api/purchases`

| Método | Rota | Finalidade |
|---|---|---|
| `GET` | `/api/purchases` | Listar compras; aceita `from`, `to` e `ingredientId`. |
| `GET` | `/api/purchases/{id}` | Consultar uma compra. |
| `POST` | `/api/purchases` | Registrar uma compra. |

### Estoque — `/api/stock`

| Método | Rota | Finalidade |
|---|---|---|
| `GET` | `/api/stock/balance` | Consultar saldos; aceita filtros como `search`, `category`, `active` e `belowMinimum`. |
| `GET` | `/api/stock/movements` | Consultar movimentações; aceita ingrediente, tipo, período e limite. |
| `POST` | `/api/stock/adjustments` | Registrar ajuste manual. |
| `POST` | `/api/stock/losses` | Registrar perda ou desperdício. |
| `GET` | `/api/stock/reconciliation` | Verificar divergências de conciliação sem corrigir. |
| `POST` | `/api/stock/reconciliation` | Executar a correção das divergências identificadas. |

### Produção

| Método | Rota | Finalidade |
|---|---|---|
| `POST` | `/api/production-simulations` | Simular produção sem alterar o banco. |
| `POST` | `/api/productions` | Confirmar e registrar produção. |
| `GET` | `/api/productions` | Listar produções; aceita `from`, `to`, `productId`, `status` e `limit`. |
| `GET` | `/api/productions/{id}` | Consultar detalhes de uma produção. |

> Os endpoints acima foram conferidos nos controllers presentes no projeto. Painel, relatórios, configurações e backup ainda não possuem endpoints próprios implementados.

---

## 🖥️ Frontend

O frontend é servido pelo Spring Boot a partir de `src/main/resources/static` e utiliza JavaScript com módulos ES. As chamadas à API usam caminhos relativos, mantendo frontend e backend na mesma origem.

### Navegação atual

- Ingredientes.
- Produtos e receitas.
- Compras.
- Produção.
- Estoque.
- Histórico.
- Painel — reservado para implementação futura.
- Relatórios — reservado para implementação futura.
- Configurações — reservado para implementação futura.

Idioma: Português (Brasil).  
Moeda: Real brasileiro (R$).  
Formato de data apresentado ao usuário: DD/MM/AAAA.

---

## 🧪 Testes

Os testes automatizados estão no diretório `src/test/java` e cobrem regras de negócio e integração com o banco de dados.

Na cópia do projeto enviada para esta revisão, os relatórios Surefire registravam **129 testes, 0 falhas, 0 erros e 0 testes ignorados**. Esse número descreve os relatórios incluídos no ZIP e pode mudar conforme novos testes forem adicionados.

Coberturas presentes incluem:

- Conversão e validação de unidades.
- Cadastro de ingredientes e produtos.
- Criação e versionamento de receitas.
- Cálculo de custos.
- Registro de compras.
- Movimentações e conciliação de estoque.
- Simulação de produção.
- Confirmação de produção.
- Rollback em caso de falha durante a confirmação.

### Executar os testes

No Fedora/Linux, a partir do diretório `sistema-salgados`:

```bash
./mvnw test
```

Para executar a aplicação:

```bash
./mvnw spring-boot:run
```

A aplicação fica disponível localmente em:

```text
http://127.0.0.1:8080
```

Caso o Maven Wrapper não tenha permissão de execução:

```bash
chmod +x mvnw
```

---

## 💻 Requisitos e configuração do ambiente

- JDK 25, conforme definido em `pom.xml`.
- Maven Wrapper incluído no projeto (não é necessário instalar Maven separadamente para o fluxo usual).
- Navegador web atualizado.
- Fedora/Linux é o ambiente inicial utilizado no desenvolvimento.

### Clonar e executar

O repositório contém o diretório da aplicação chamado `sistema-salgados` na raiz do projeto:

```bash
git clone <URL_DO_REPOSITORIO>
cd <NOME_DO_REPOSITORIO>/sistema-salgados
chmod +x mvnw
./mvnw spring-boot:run
```

Para executar os testes:

```bash
./mvnw test
```

---

## 🔒 Execução, rede e segurança

A configuração atual em `application.properties` utiliza:

```properties
server.address=127.0.0.1
server.port=8080
```

Isso significa que a aplicação aceita conexões somente pelo próprio computador. O acesso padrão é local e não fica disponível automaticamente para outros computadores da rede.

O projeto foi concebido para uso individual e **ainda não possui autenticação de usuários**. Antes de permitir acesso pela rede local ou pela internet, será necessário rever a configuração de rede e implementar controles de acesso adequados. Não exponha a porta da aplicação diretamente à internet.

O banco e seus dados ficam fora do repositório. O arquivo `empresa.db`, cópias de segurança e dados reais não devem ser enviados ao GitHub.

---

## 📁 Estrutura atual do repositório

```text
ProjetoSalgados/
│
├── README.md
│
└── sistema-salgados/
    ├── .mvn/
    │   └── wrapper/
    ├── mvnw
    ├── mvnw.cmd
    ├── pom.xml
    ├── .gitignore
    │
    └── src/
        ├── main/
        │   ├── java/br/com/salgados/
        │   │   ├── config/
        │   │   ├── controller/
        │   │   ├── domain/
        │   │   │   ├── enums/
        │   │   │   ├── model/
        │   │   │   └── service/
        │   │   ├── dto/
        │   │   │   ├── request/
        │   │   │   └── response/
        │   │   ├── exception/
        │   │   ├── repository/
        │   │   └── util/
        │   │
        │   └── resources/
        │       ├── application.properties
        │       ├── schema.sql
        │       └── static/
        │           ├── index.html
        │           ├── css/
        │           └── js/
        │               ├── app.js
        │               ├── api.js
        │               ├── format.js
        │               ├── ui.js
        │               └── pages/
        │
        └── test/java/br/com/salgados/
            └── domain/service/
```

Arquivos gerados durante a compilação e execução, como `target/`, não fazem parte do código-fonte que deve ser versionado.

---

## 🗺️ Próximas etapas

As próximas entregas devem priorizar a estabilização do fluxo principal e a conclusão dos recursos que ainda estão reservados.

1. **Estabilização:** validar persistência após reiniciar a aplicação e revisar os fluxos completos de compra, estoque e produção.
2. **Backup e restauração:** implementar cópia consistente do SQLite, validação e procedimento de recuperação.
3. **Painel:** apresentar saldo de estoque, alertas, produções recentes e indicadores úteis.
4. **Relatórios:** consolidar custos, consumo, compras e produção por período.
5. **Configurações:** disponibilizar preferências atualmente mantidas internamente, como a margem-alvo.
6. **Testes de frontend:** testar navegação, formulários, mensagens e fluxos completos no navegador.
7. **Distribuição:** preparar inicialização simplificada e empacotamento para o ambiente de uso.
8. **Acesso em rede local:** somente se necessário, após definir como proteger a aplicação sem autenticação multiusuário.

Funcionalidades como pedidos, vendas, clientes, entregas, produtos acabados e sincronização em nuvem permanecem fora do escopo atual.

---

## 👨‍💻 Desenvolvimento

Projeto desenvolvido individualmente, com foco na aplicação prática de:

- Programação Orientada a Objetos e organização em camadas.
- Java e Spring Boot.
- Desenvolvimento web com HTML, CSS e JavaScript.
- APIs REST e comunicação HTTP.
- SQL e modelagem relacional.
- Persistência com SQLite e JDBC.
- Regras de negócio, transações e integridade de dados.
- Testes unitários e de integração.
- Controle de versão com Git.

## 📄 Licença

A licença do projeto ainda não foi definida.