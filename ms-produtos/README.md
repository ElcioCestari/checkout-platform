# ms-produtos

Microsserviço dono do catálogo de produtos (planos de assinatura). Os dados ficam no PostgreSQL, no banco próprio `ms_produtos`.

## Executar

Precisa de um PostgreSQL com o banco `ms_produtos`. O mais simples é subir só o banco do compose, a partir da raiz do repositório:

```bash
docker compose -f infrastructure/docker-compose.yml up -d postgres
```

```bash
./mvnw spring-boot:run          # porta 8081
SERVER_PORT=9091 ./mvnw spring-boot:run
./mvnw test                     # precisa do Docker (PostgreSQL via Testcontainers)
```

| Variável | Padrão | Uso |
|---|---|---|
| `SERVER_PORT` | `8081` | Porta HTTP |
| `MS_PRODUTOS_DB_URL` | `jdbc:postgresql://localhost:5432/ms_produtos` | URL JDBC |
| `MS_PRODUTOS_DB_USERNAME` | `ms_produtos` | Usuário do banco |
| `MS_PRODUTOS_DB_PASSWORD` | `ms_produtos` | Senha do banco (padrão só para desenvolvimento) |

Docker: `docker build -t ms-produtos .` e rode com `MS_PRODUTOS_DB_URL` apontando para um PostgreSQL alcançável pelo container. No compose isso já vem configurado.

## Banco de dados

- **Tabela `product`**: `slug` (chave), `name`, `description`, `price` (`NUMERIC(10,2)`, maior que zero) e `currency`.
- **Migrations do Flyway** (`src/main/resources/db/migration`), executadas na subida:
  - `V1__create_product_table.sql` cria a tabela;
  - `V2__insert_catalog_products.sql` insere os três planos.
- **Validação do esquema:** o Hibernate só confere o esquema (`ddl-auto: validate`) e não cria tabelas.
- **Entidade separada do modelo:** `ProductJpaEntity` mapeia a tabela, e o `record Product` continua sendo o modelo usado pelo serviço. Ao ler uma linha, o `Product` revalida as regras do produto.
- **Alterar o catálogo:** cada mudança vira uma nova migration (por exemplo, `V3__...sql`). Nunca edite uma migration que já foi aplicada.

## API

### `GET /products/{slug}`

`200`:

```json
{
  "slug": "premium",
  "name": "Plano Premium",
  "description": "Assinatura mensal com catálogo completo",
  "price": 39.90,
  "currency": "BRL"
}
```

`404` (produto inexistente):

```json
{ "code": "PRODUCT_NOT_FOUND", "message": "Product not found: ultra" }
```

Outros erros seguem o mesmo formato `{code, message}`: `RESOURCE_NOT_FOUND` (404), `METHOD_NOT_ALLOWED` (405) e `UNEXPECTED_ERROR` (500). A busca pelo slug é exata.

| slug | Nome | Preço |
|---|---|---|
| `basico` | Plano Básico | 19,90 BRL |
| `premium` | Plano Premium | 39,90 BRL |
| `familia` | Plano Família | 59,90 BRL |

## Health check

Só o endpoint `health` do Actuator é exposto, sem detalhes internos:

```bash
curl -s http://localhost:8081/actuator/health            # {"groups":["liveness","readiness"],"status":"UP"}
curl -s http://localhost:8081/actuator/health/liveness   # {"status":"UP"}
curl -s http://localhost:8081/actuator/health/readiness  # {"status":"UP"}
```

A readiness inclui o banco (`readinessState,db`): sem o PostgreSQL, ela vai para `DOWN` (503) e a liveness continua `UP`. Os demais endpoints do Actuator devolvem 404.

## Estrutura

```
src/main/java/com/elciocestari/msprodutos
├── controller/   # ProductController, ApiExceptionHandler
├── service/      # ProductService (regra: produto inexistente → ProductNotFoundException)
├── repository/   # ProductRepository (interface) + JpaProductRepository, ProductJpaEntity, ProductJpaRepository
├── dto/          # ProductResponse, ErrorResponse (contrato HTTP)
├── entity/       # Product (modelo interno, não exposto)
└── exception/    # ProductNotFoundException
```

O serviço depende só da interface `ProductRepository`. A implementação PostgreSQL (`JpaProductRepository`) delega a um repositório Spring Data e converte a entidade JPA no `record Product`. Um pacote `config` não foi criado porque ainda não há configuração própria além do `application.yaml`.

## Testes

| Suíte | Tipo | O que cobre |
|---|---|---|
| `ProductServiceTest` | Unitário (repositório simulado por lambda) | Produto encontrado e inexistente |
| `ProductControllerTest` | Integração (`@SpringBootTest` + MockMvc + PostgreSQL via Testcontainers) | 200 por slug lendo o catálogo inserido pela migration, todos os planos, 404 de produto, rota inexistente, método não suportado |
| `HealthEndpointTest` | Integração (`@SpringBootTest` + MockMvc) | Health, liveness e readiness `UP` sem detalhes; demais endpoints do Actuator não expostos |
