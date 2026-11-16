# ms-payment

Microsserviço de processamento de pagamentos. Recebe uma solicitação de pagamento do BFF, executa o **gateway simulado** (sem integração real), decide entre aprovação e recusa e registra cada tentativa no PostgreSQL, no banco próprio `ms_payment`.

Não conhece carrinhos nem o banco do BFF: recebe tudo o que precisa no corpo da requisição.

## Executar

Precisa de um PostgreSQL com o banco `ms_payment`. O mais simples é subir só o banco do compose, a partir da raiz do repositório:

```bash
docker compose -f infrastructure/docker-compose.yml up -d postgres
```

```bash
./mvnw spring-boot:run          # porta 8083
SERVER_PORT=9093 ./mvnw spring-boot:run
./mvnw test                     # precisa do Docker (PostgreSQL via Testcontainers)
```

| Variável | Padrão | Uso |
|---|---|---|
| `SERVER_PORT` | `8083` | Porta HTTP |
| `MS_PAYMENT_DB_URL` | `jdbc:postgresql://localhost:5432/ms_payment` | URL JDBC |
| `MS_PAYMENT_DB_USERNAME` | `ms_payment` | Usuário do banco |
| `MS_PAYMENT_DB_PASSWORD` | `ms_payment` | Senha do banco (padrão só para desenvolvimento) |
| `PAYMENT_GATEWAY_SIMULATED_DELAY` | `0ms` | Latência do gateway simulado, só para reproduzir timeout/concorrência localmente |

Docker: `docker build -t ms-payment .` e rode com `MS_PAYMENT_DB_URL` apontando para um PostgreSQL alcançável pelo container. No compose isso já vem configurado.

## API

### `POST /payments`

Header obrigatório: `Idempotency-Key: <uuid>`, gerado pelo BFF por tentativa de pagamento e repetido em toda
repetição da mesma tentativa. O gateway é executado **no máximo uma vez por chave** (restrição UNIQUE no banco).

Requisição (cartão):

```json
{
  "cartId": "3f2a1b4c-...",
  "amount": 39.90,
  "currency": "BRL",
  "method": { "name": "Cartão de Crédito", "type": "CREDIT_CARD" },
  "card": { "lastDigits": "4242" }
}
```

No Pix, `method.type` é `PIX` e `card` não é enviado (ou vem `null`).

- **Só os 4 últimos dígitos.** O número completo, o CVV, o titular e a validade não chegam a este serviço: o BFF valida o cartão e envia apenas o necessário para a simulação.
- **Valor calculado pelo BFF.** `amount` e `currency` vêm do carrinho gravado no BFF, nunca do frontend.

`201 Created`, tanto para aprovado quanto para recusado. A tentativa foi processada e registrada, e o resultado está em `status`.
Repetir a mesma chave com os mesmos dados devolve `200 OK` com o header `Idempotent-Replayed: true` e exatamente o
resultado gravado, sem chamar o gateway:

```json
{
  "paymentId": "9b1c...",
  "cartId": "3f2a1b4c-...",
  "status": "APPROVED",
  "method": "Cartão de Crédito",
  "amount": 39.90,
  "currency": "BRL",
  "lastDigits": "4242",
  "pixCode": null,
  "processedAt": "2026-11-15T12:00:00Z"
}
```

| Situação | `status` | `lastDigits` | `pixCode` |
|---|---|---|---|
| Cartão (crédito ou débito) não terminado em `0002` | `APPROVED` | 4 últimos dígitos | `null` |
| Cartão terminado em `0002` | `DECLINED` | `0002` | `null` |
| Pix | `APPROVED` | `null` | Código simulado, ex.: `PIX-3F9A1C2B` |

Erros seguem o formato `{code, message}`:

| Código | HTTP | Quando |
|---|---|---|
| `IDEMPOTENCY_KEY_CONFLICT` | 409 | A chave já foi usada com outros dados (carrinho, valor, moeda, meio ou últimos dígitos). O gateway não é chamado |
| `PAYMENT_IN_PROGRESS` | 409 | A chave ainda está sendo processada por outra requisição (header `Retry-After: 1`). O gateway não é chamado; repetir depois devolve o resultado |
| `INVALID_REQUEST` | 400 | `Idempotency-Key` ausente ou que não é UUID, campo obrigatório ausente, `cartId` que não é UUID, valor ≤ 0, moeda inválida, tipo de meio desconhecido, cartão sem 4 dígitos ou cartão enviado no Pix, JSON malformado |
| `UNSUPPORTED_MEDIA_TYPE` | 415 | `Content-Type` diferente de `application/json` |
| `RESOURCE_NOT_FOUND` | 404 | Rota inexistente |
| `METHOD_NOT_ALLOWED` | 405 | Método HTTP não suportado |
| `UNEXPECTED_ERROR` | 500 | Falha inesperada (o detalhe vai só para o log) |

## Banco de dados

- **Tabela `payment`:** uma linha por tentativa, aprovada ou recusada. Guarda `payment_id`, `cart_id`, meio (`method_name`, `method_type`), `amount`, `currency`, `status`, `card_last_digits` ou `pix_code`, e `processed_at`. Número completo e CVV não existem no esquema.
- **`cart_id` não é único:** um carrinho pode ter uma tentativa recusada seguida de uma aprovada. Há um índice por `cart_id`.
- **Esquema:** vem do Flyway (`V1__create_payment_table.sql`); o Hibernate só valida (`ddl-auto: validate`).

## Health check

Só o endpoint `health` do Actuator é exposto, sem detalhes. A readiness inclui o banco (`readinessState,db`): sem o PostgreSQL, ela vai para `DOWN` (503) e a liveness continua `UP`.

```bash
curl -s http://localhost:8083/actuator/health/readiness  # {"status":"UP"}
```

## Estrutura

```
src/main/java/com/elciocestari/mspayment
├── controller/   # PaymentController (POST /payments), ApiExceptionHandler
├── service/      # PaymentService (processa e registra), PaymentCommand (regras da requisição)
├── gateway/      # SimulatedPaymentGateway (recusa do final 0002, código Pix)
├── repository/   # PaymentRepository (interface) + JpaPaymentRepository, PaymentJpaEntity, PaymentJpaRepository
├── dto/          # PaymentRequest, PaymentResponse, ErrorResponse (contrato HTTP)
├── entity/       # Payment, PaymentStatus, PaymentMethodType (modelo interno)
├── exception/    # InvalidPaymentRequestException
└── config/       # Clock
```

## Testes

| Suíte | Tipo | O que cobre |
|---|---|---|
| `PaymentCommandTest` | Unitário | Regras da requisição: campos obrigatórios, valor, moeda, 4 dígitos para cartão, nenhum cartão no Pix |
| `SimulatedPaymentGatewayTest` | Unitário | Aprovação de cartão, recusa do final `0002` (crédito e débito), Pix aprovado com código |
| `PaymentServiceTest` | Unitário (repositório simulado) | Pagamento aprovado e recusado registrados, Pix com código, horário do processamento |
| `PaymentControllerTest` | Integração (`@SpringBootTest` + MockMvc + PostgreSQL via Testcontainers) | 201 aprovado e gravado sem dados de cartão, recusa do `0002` gravada, Pix, 400 para requisição inválida e JSON malformado, 404 e 405 |
| `HealthEndpointTest` | Integração | Health, liveness e readiness `UP` sem detalhes; demais endpoints do Actuator não expostos |

## Limitações

- **Sem idempotência.** Duas requisições iguais geram duas cobranças. O BFF evita isso reservando o carrinho antes de chamar este serviço, mas o serviço em si não protege.
- **Sem consulta de pagamento.** Não há endpoint para o BFF perguntar "o pagamento deste carrinho foi aprovado?". Isso seria a base para reconciliar os carrinhos que ficam em `PROCESSING` no BFF depois de um timeout.
