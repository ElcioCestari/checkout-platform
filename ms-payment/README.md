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
./mvnw test                     # precisa do Docker (PostgreSQL e RabbitMQ via Testcontainers)
```

| Variável | Padrão | Uso |
|---|---|---|
| `SERVER_PORT` | `8083` | Porta HTTP |
| `MS_PAYMENT_DB_URL` | `jdbc:postgresql://localhost:5432/ms_payment` | URL JDBC |
| `MS_PAYMENT_DB_USERNAME` | `ms_payment` | Usuário do banco |
| `MS_PAYMENT_DB_PASSWORD` | `ms_payment` | Senha do banco (padrão só para desenvolvimento) |
| `PAYMENT_GATEWAY_SIMULATED_DELAY` | `0ms` | Latência do gateway simulado, só para reproduzir timeout/concorrência localmente |
| `RABBITMQ_HOST` / `RABBITMQ_PORT` | `localhost` / `5672` | Broker onde os resultados são publicados |
| `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` | `guest` / `guest` | Credenciais do broker (no compose: `checkout` / `checkout`) |
| `PAYMENT_OUTBOX_PUBLISHER_ENABLED` | `true` | Liga o envio da outbox ao broker nesta instância |
| `PAYMENT_OUTBOX_PUBLISHER_INTERVAL` | `500ms` | Intervalo entre duas leituras da outbox |

O RabbitMQ é opcional para subir e para aceitar pagamentos: sem ele, os eventos ficam na outbox e são enviados quando ele voltar.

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

## Eventos (RabbitMQ)

Cada tentativa concluída gera **um** evento, publicado na exchange `payments` (tipo `topic`, durável):

| Routing key | `eventType` | Quando |
|---|---|---|
| `payment.approved` | `PaymentApproved` | Gateway aprovou |
| `payment.declined` | `PaymentDeclined` | Gateway recusou |

```json
{
  "eventId": "5d0c...",
  "eventType": "PaymentApproved",
  "paymentId": "9b1c...",
  "cartId": "3f2a1b4c-...",
  "idempotencyKey": "e341...",
  "status": "APPROVED",
  "amount": 39.90,
  "currency": "BRL",
  "processedAt": "2026-11-15T12:00:00.123456Z"
}
```

- **Sem dados de cartão:** nem os 4 últimos dígitos vão no evento. Quem consome identifica a tentativa pela `idempotencyKey`.
- **Transactional outbox:** o evento é gravado na tabela `payment_outbox` **na mesma transação** que grava o resultado. Ou existem os dois, ou nenhum: se a gravação do evento falhar, o resultado também não é gravado. Uma requisição repetida (replay) não gera outro evento.
- **Publicação:** o `OutboxPublisher` lê os pendentes a cada `PAYMENT_OUTBOX_PUBLISHER_INTERVAL`, do mais antigo para o mais novo (JPA com `PESSIMISTIC_WRITE` e lock timeout `-2`, que o Hibernate gera como `FOR NO KEY UPDATE SKIP LOCKED`; assim várias instâncias não enviam a mesma linha ao mesmo tempo). O evento só é marcado `published_at` depois que o broker **confirma** (*publisher confirms*) e o **entrega a pelo menos uma fila** (`mandatory`). Sem confirmação, ele fica pendente e é reenviado na próxima rodada, mantendo a ordem.
- **Entrega *at-least-once*:** o mesmo evento pode chegar mais de uma vez (ex.: o serviço cai depois da confirmação e antes de marcar). `message-id` = `eventId`, e quem consome deve ser idempotente (o BFF é, pela chave).
- **Broker fora do ar:** os pagamentos continuam sendo aceitos e os eventos acumulam na outbox. O publicador registra um aviso por queda (não um por rodada) e outro quando volta.
- **Topologia:** este serviço declara só a exchange. Filas e bindings são de cada consumidor (o BFF declara `bff.payment-results` e a sua DLQ).

## Banco de dados

- **Tabela `payment`:** uma linha por tentativa, aprovada ou recusada. Guarda `payment_id`, `cart_id`, meio (`method_name`, `method_type`), `amount`, `currency`, `status`, `card_last_digits` ou `pix_code`, e `processed_at`. Número completo e CVV não existem no esquema.
- **`cart_id` não é único:** um carrinho pode ter uma tentativa recusada seguida de uma aprovada. Há um índice por `cart_id`.
- **Tabela `payment_outbox`:** um evento por tentativa concluída (`UNIQUE (payment_id)`), com `event_type`, `routing_key`, `payload` (JSONB), `created_at` e `published_at` (nulo enquanto pendente; índice parcial nos pendentes). As linhas publicadas ficam na tabela.
- **Esquema:** vem do Flyway (`V1__create_payment_table.sql`, `V2__add_payment_idempotency.sql`, `V3__create_payment_outbox.sql`); o Hibernate só valida (`ddl-auto: validate`).

## Health check

Só o endpoint `health` do Actuator é exposto, sem detalhes. A readiness inclui o banco (`readinessState,db`): sem o PostgreSQL, ela vai para `DOWN` (503) e a liveness continua `UP`. O RabbitMQ não entra no health nem na readiness (`management.health.rabbit.enabled: false`), porque os pagamentos são aceitos sem ele.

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
├── messaging/    # PaymentResultEvent, PaymentOutbox (+ PaymentOutboxJpaEntity, PaymentOutboxJpaRepository), OutboxPublisher, exchange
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
| `PaymentConcurrencyTest`, `PaymentRestartTest` | Integração (HTTP real + PostgreSQL) | Requisições simultâneas com a mesma chave executam o gateway uma vez; resultado devolvido por outra instância depois de um restart |
| `PaymentOutboxTest` | Integração (PostgreSQL) | Aprovado e recusado gravam um evento pendente com a routing key certa, sem dados de cartão; replay não grava outro evento |
| `PaymentOutboxAtomicityTest` | Integração (PostgreSQL) | Se o evento não puder ser gravado, o resultado também não é (tentativa continua `PROCESSING`) |
| `PaymentOutboxLockTest` | Integração (PostgreSQL) | Dois publicadores ao mesmo tempo: o segundo não espera nem recebe os eventos travados pelo primeiro (`SKIP LOCKED`) |
| `OutboxPublisherTest` | Integração (RabbitMQ e PostgreSQL via Testcontainers) | Evento publicado com confirmação, `message-id` = `eventId` e marcado como publicado; evento que nenhuma fila recebe continua pendente até existir uma fila |

## Limitações

- **Queda durante a chamada ao gateway:** a tentativa fica `PROCESSING` e não há resultado para publicar. Uma repetição com a mesma chave recebe `409 PAYMENT_IN_PROGRESS`. Resolver exigiria consultar o gateway real, que aqui é simulado.
- **Sem consulta de pagamento:** não há endpoint `GET` para o resultado; quem precisa dele recebe pelo evento ou repetindo o `POST` com a mesma chave.
- **Outbox sem limpeza:** as linhas publicadas ficam na tabela. Em produção, uma rotina apagaria as antigas.
