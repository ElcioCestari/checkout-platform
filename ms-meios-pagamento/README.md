# ms-meios-pagamento

Microsserviço dono dos meios de pagamento aceitos pela plataforma. Os dados ficam em memória nesta etapa.

Ele só **disponibiliza** os meios aceitos. Não processa pagamento e não sabe nada de carrinho: decidir quais meios foram oferecidos em um carrinho e validar o meio escolhido no checkout continua sendo responsabilidade do BFF.

## Executar

```bash
./mvnw spring-boot:run          # porta 8082
SERVER_PORT=9092 ./mvnw spring-boot:run
./mvnw test
```

Docker: `docker build -t ms-meios-pagamento . && docker run --rm -p 8082:8082 ms-meios-pagamento`.

## API

### `GET /payment-methods`

`200`:

```json
[
  { "name": "Cartão de Crédito", "type": "CREDIT_CARD" },
  { "name": "Cartão de Débito", "type": "DEBIT_CARD" },
  { "name": "Pix", "type": "PIX" }
]
```

- `name`: nome exibido ao usuário. É o identificador que o frontend envia no checkout.
- `type`: tipo do meio (`CREDIT_CARD`, `DEBIT_CARD`, `PIX`). O BFF usa o tipo para saber se o meio exige dados de cartão.
- A ordem da lista é a ordem de exibição.

Erros seguem o formato `{code, message}`: `RESOURCE_NOT_FOUND` (404), `METHOD_NOT_ALLOWED` (405) e `UNEXPECTED_ERROR` (500).

## Health check

Só o endpoint `health` do Actuator é exposto, sem detalhes internos:

```bash
curl -s http://localhost:8082/actuator/health            # {"groups":["liveness","readiness"],"status":"UP"}
curl -s http://localhost:8082/actuator/health/liveness   # {"status":"UP"}
curl -s http://localhost:8082/actuator/health/readiness  # {"status":"UP"}
```

Não há indicadores de dependências externas porque o serviço ainda não tem nenhuma (os dados estão em memória). Os demais endpoints do Actuator devolvem 404.

## Estrutura

```
src/main/java/com/elciocestari/msmeiospagamento
├── controller/   # PaymentMethodController, ApiExceptionHandler
├── service/      # PaymentMethodService
├── repository/   # PaymentMethodRepository (interface) + InMemoryPaymentMethodRepository
├── dto/          # PaymentMethodResponse, ErrorResponse (contrato HTTP)
└── entity/       # PaymentMethod (modelo interno, valida nome e tipo), PaymentMethodType
```

`PaymentMethodRepository` é o ponto de troca para PostgreSQL. Como no `ms-produtos`, não há pacote `config` porque ainda não existe configuração própria além do `application.yaml`.

## Testes

| Suíte | Tipo | O que cobre |
|---|---|---|
| `PaymentMethodTest` | Unitário | Invariantes do meio de pagamento (nome e tipo obrigatórios) |
| `PaymentMethodServiceTest` | Unitário | Meios aceitos e ordem de exibição |
| `PaymentMethodControllerTest` | Integração (`@SpringBootTest` + MockMvc) | 200 com a lista, rota inexistente, método não suportado |
| `HealthEndpointTest` | Integração (`@SpringBootTest` + MockMvc) | Health, liveness e readiness `UP` sem detalhes; demais endpoints do Actuator não expostos |
