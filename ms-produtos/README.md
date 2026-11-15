# ms-produtos

Microsserviço dono do catálogo de produtos (planos de assinatura). Os dados ficam em memória nesta etapa.

## Executar

```bash
./mvnw spring-boot:run          # porta 8081
SERVER_PORT=9091 ./mvnw spring-boot:run
./mvnw test
```

Docker: `docker build -t ms-produtos . && docker run --rm -p 8081:8081 ms-produtos`.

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

Não há indicadores de dependências externas porque o serviço ainda não tem nenhuma (os dados estão em memória). Os demais endpoints do Actuator devolvem 404.

## Estrutura

```
src/main/java/com/elciocestari/msprodutos
├── controller/   # ProductController, ApiExceptionHandler
├── service/      # ProductService (regra: produto inexistente → ProductNotFoundException)
├── repository/   # ProductRepository (interface) + InMemoryProductRepository
├── dto/          # ProductResponse, ErrorResponse (contrato HTTP)
├── entity/       # Product (modelo interno, não exposto)
└── exception/    # ProductNotFoundException
```

`ProductRepository` é o ponto de troca para PostgreSQL. Um pacote `config` não foi criado porque ainda não há configuração própria além do `application.yaml`.

## Testes

| Suíte | Tipo | O que cobre |
|---|---|---|
| `ProductServiceTest` | Unitário | Produto encontrado e inexistente |
| `ProductControllerTest` | Integração (`@SpringBootTest` + MockMvc) | 200 por slug, todos os planos, 404 de produto, rota inexistente, método não suportado |
| `HealthEndpointTest` | Integração (`@SpringBootTest` + MockMvc) | Health, liveness e readiness `UP` sem detalhes; demais endpoints do Actuator não expostos |
