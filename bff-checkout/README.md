# Checkout BFF

BFF (Backend for Frontend) de checkout de assinaturas em Spring Boot. Expõe duas operações para o frontend:

- **Pré-checkout**: monta o carrinho com os produtos escolhidos e devolve os meios de pagamento disponíveis.
- **Checkout**: valida o carrinho e o meio escolhido, delega a cobrança ao [`ms-payment`](../ms-payment) (gateway **simulado**, sem integração real) e devolve o comprovante.

Os produtos vêm do microsserviço [`ms-produtos`](../ms-produtos) e os meios de pagamento do [`ms-meios-pagamento`](../ms-meios-pagamento), ambos consultados por HTTP. O pagamento é processado pelo [`ms-payment`](../ms-payment), também por HTTP. Todos são consumidos por interfaces próprias (ports), e nenhum dado de produto ou pagamento fica fixo no controller.

O BFF continua dono do carrinho: cria, valida, controla o estado (`PENDING`, `PROCESSING`, `APPROVED`) e impede pagamento duplicado. O `ms-payment` decide o resultado da cobrança.

> Este README cobre só o BFF. A visão geral do monorepo está no [README da raiz](../README.md).

---

## Sumário

- [Requisitos](#requisitos)
- [Como subir](#como-subir)
- [Como testar](#como-testar)
- [API](#api)
- [Contrato de erro](#contrato-de-erro)
- [Regras de negócio](#regras-de-negócio)
- [Arquitetura](#arquitetura)
- [Segurança de dados de cartão](#segurança-de-dados-de-cartão)
- [Observabilidade](#observabilidade)
- [Resiliência](#resiliência)
- [Decisões e limitações](#decisões-e-limitações)

---

## Requisitos

| Forma de execução | Requisito |
|---|---|
| Local | Java 21 ou superior (o Maven vem pelo wrapper `./mvnw`) |
| Docker | Docker e Docker Compose. Não precisa de Java na máquina |

Stack: Java 21 · Spring Boot 4 (Web MVC, Actuator, Data JPA) · PostgreSQL · Flyway · Resilience4j · JUnit 5 · Mockito · Testcontainers · Docker.

Os testes precisam do **Docker**, porque usam um PostgreSQL real via Testcontainers.

---

## Como subir

O BFF precisa do **PostgreSQL** (banco `checkout_bff`) para subir: o Flyway cria as tabelas na inicialização. Para rodar localmente, suba só o banco do compose: `docker compose -f infrastructure/docker-compose.yml up -d postgres` (a partir da raiz do repositório).

O pré-checkout depende do `ms-produtos` e do `ms-meios-pagamento`. Sem eles, o BFF sobe normalmente, mas o pré-checkout devolve `503 PRODUCT_CATALOG_UNAVAILABLE` ou `503 PAYMENT_METHODS_UNAVAILABLE`. O checkout não consulta o `ms-meios-pagamento`: usa os meios registrados no carrinho.

O **RabbitMQ** é opcional para subir: sem ele, o checkout funciona normalmente e só a [reconciliação por eventos](#reconciliação-de-pagamentos-por-eventos-rabbitmq) fica parada até o broker voltar. Para rodar localmente com ele: `docker compose -f infrastructure/docker-compose.yml up -d postgres rabbitmq` e `RABBITMQ_USERNAME=checkout RABBITMQ_PASSWORD=checkout`.

### Localmente

```bash
cd bff-checkout
./mvnw spring-boot:run
```

A aplicação sobe em `http://localhost:8080` e procura o `ms-produtos` em `http://localhost:8081` e o `ms-meios-pagamento` em `http://localhost:8082`. Para mudar:

```bash
MS_PRODUTOS_URL=http://localhost:9091 MS_MEIOS_PAGAMENTO_URL=http://localhost:9092 \
  ./mvnw spring-boot:run -Dspring-boot.run.arguments=--server.port=8090
```

| Variável | Padrão | Uso |
|---|---|---|
| `MS_PRODUTOS_URL` | `http://localhost:8081` | URL base do `ms-produtos` |
| `MS_PRODUTOS_CONNECT_TIMEOUT` | `2s` | Timeout de conexão |
| `MS_PRODUTOS_READ_TIMEOUT` | `3s` | Timeout de leitura |
| `MS_MEIOS_PAGAMENTO_URL` | `http://localhost:8082` | URL base do `ms-meios-pagamento` |
| `MS_MEIOS_PAGAMENTO_CONNECT_TIMEOUT` | `2s` | Timeout de conexão |
| `MS_MEIOS_PAGAMENTO_READ_TIMEOUT` | `3s` | Timeout de leitura |
| `MS_PAYMENT_URL` | `http://localhost:8083` | URL base do `ms-payment` |
| `MS_PAYMENT_CONNECT_TIMEOUT` | `2s` | Timeout de conexão |
| `MS_PAYMENT_READ_TIMEOUT` | `5s` | Tempo máximo de espera pela resposta do pagamento |
| `BFF_DB_URL` | `jdbc:postgresql://localhost:5432/checkout_bff` | URL JDBC do banco do BFF |
| `BFF_DB_USERNAME` | `checkout_bff` | Usuário do banco |
| `BFF_DB_PASSWORD` | `checkout_bff` | Senha do banco (padrão só para desenvolvimento) |
| `RABBITMQ_HOST` / `RABBITMQ_PORT` | `localhost` / `5672` | Broker dos resultados de pagamento |
| `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` | `guest` / `guest` | Credenciais do broker (no compose: `checkout` / `checkout`) |
| `PAYMENT_RESULTS_MAX_RETRIES` | `4` | Novas tentativas de um evento que falhou (ex.: banco fora do ar) antes de ir para a DLQ |
| `PAYMENT_RESULTS_RETRY_INTERVAL` | `1s` | Espera antes da primeira nova tentativa (dobra a cada tentativa, até 10s) |

Circuit breaker e rate limit têm variáveis próprias, descritas em [Resiliência](#resiliência).

### Com Docker Compose

O compose fica em `infrastructure/` e sobe o BFF junto com o PostgreSQL, o RabbitMQ, o `ms-produtos`, o `ms-meios-pagamento` e o `ms-payment`. Veja o [README da raiz](../README.md#executando-as-três-aplicações-juntas).

### Com Docker (sem Compose)

```bash
docker build -t checkout-bff .
docker run --rm -p 8080:8080 \
  -e BFF_DB_URL=jdbc:postgresql://host.docker.internal:5432/checkout_bff checkout-bff
```

Sem Compose, o container precisa alcançar um PostgreSQL. Ajuste `BFF_DB_URL` para o endereço do banco.

Sobre a imagem:
- O build é **multi-stage**: compila com JDK 21 e roda só com JRE 21.
- A aplicação roda com **usuário não-root**.
- As dependências Maven ficam em uma camada própria, para aproveitar o cache entre builds.
- O build da imagem **não roda os testes** (`-DskipTests`). Eles rodam com `./mvnw test`, localmente ou na CI.
- Opções da JVM podem ser passadas por `JAVA_TOOL_OPTIONS` (o padrão é `-XX:MaxRAMPercentage=75`).

---

## Como testar

### Testes automatizados

```bash
./mvnw test   # precisa do Docker (PostgreSQL e RabbitMQ via Testcontainers)
```

| Suíte | Tipo | O que cobre |
|---|---|---|
| `MsProdutosProductCatalogAdapterTest` | Unitário (`MockRestServiceServer`) | Mapeamento do DTO do `ms-produtos`, 404 → produto inexistente, 5xx/falha de conexão/payload vazio → catálogo indisponível |
| `MsMeiosPagamentoPaymentMethodsAdapterTest` | Unitário (`MockRestServiceServer`) | Mapeamento do DTO do `ms-meios-pagamento`, tipo desconhecido ignorado, lista vazia, 4xx/5xx/falha de conexão/payload vazio → meios indisponíveis |
| `PreCheckoutServiceTest` | Unitário (Mockito) | Criação do carrinho com os meios oferecidos, produto inexistente, meios indisponíveis ou vazios sem criar carrinho |
| `MsPaymentPaymentProcessorAdapterTest` | Unitário (`MockRestServiceServer`) | Corpo enviado ao `ms-payment` (só os 4 últimos dígitos), aprovação, recusa, Pix, e a classificação das falhas: conexão recusada, timeout de conexão e 4xx → não processado; timeout de leitura, 5xx e resposta vazia ou desconhecida → resultado desconhecido |
| `CheckoutServiceTest` | Unitário (Mockito) | Aprovação, recusa com liberação do carrinho, meio indisponível, pagamento duplicado, validações de cartão, envio apenas de dados sanitizados, carrinho liberado quando o pagamento certamente não foi processado e mantido em `PROCESSING` quando o resultado é desconhecido |
| `CheckoutBffApplicationTests` | Integração (`@SpringBootTest` + MockMvc) | Contratos HTTP de sucesso (crédito, débito e Pix), recusa, duplicidade, meio não oferecido, produto inexistente, catálogo e meios de pagamento indisponíveis, checkout usando os meios do carrinho com o `ms-meios-pagamento` fora do ar e erros de protocolo. Usa versões falsas dos microsserviços (`FakeMsProdutosServer`, `FakeMsMeiosPagamentoServer` e `FakeMsPaymentServer`, `HttpServer` do JDK), então não precisa dos serviços reais rodando |
| `PaymentServiceIntegrationTest` | Integração (HTTP real com o `FakeMsPaymentServer`) | Valor enviado vindo do carrinho, sem número completo, CVV ou titular; recusa libera o carrinho; carrinho aprovado não chama o `ms-payment` de novo; 5xx e timeout mantêm o carrinho em `PROCESSING` (`PAYMENT_NOT_CONFIRMED`); 4xx libera o carrinho (`PAYMENT_SERVICE_UNAVAILABLE`) |
| `PaymentServiceDownIntegrationTest` | Integração | `ms-payment` fora do ar (conexão recusada): `503 PAYMENT_SERVICE_UNAVAILABLE` e carrinho liberado |
| `CircuitBreakerIntegrationTest` | Integração (proxy real do `@CircuitBreaker`) | Chamadas normais mantêm o circuito fechado, falhas abrem o circuito, circuito aberto devolve 503 no contrato de erro sem chamar o serviço, 404 não abre o circuito, circuitos independentes, recuperação em HALF_OPEN (fecha se o serviço voltou, reabre se falhar). Usa espera de 500ms para não deixar o teste lento |
| `RateLimitIntegrationTest` | Integração (proxy real do `@RateLimiter`) | Requisições dentro do limite, 429 no contrato de erro, requisição bloqueada não processa o checkout, outros endpoints não afetados. Cada teste sobe um contexto novo, porque o limite é compartilhado |
| `JpaCartRepositoryTest` | Integração (PostgreSQL via Testcontainers) | Gravação e leitura do carrinho mantendo a ordem e produtos repetidos, transições `PENDING → PROCESSING → APPROVED` e liberação para `PENDING`, transições inválidas, carrinho inexistente e **10 claims simultâneos do mesmo carrinho com só um vencedor** |
| `HealthEndpointTest` | Integração | Health, liveness e readiness `UP` mesmo com os microsserviços fora do ar, sem detalhes, demais endpoints do Actuator não expostos |
| `PaymentReconciliationServiceTest` | Unitário (repositório em memória) | Resultado aprovado conclui o carrinho que espera aquela tentativa; repetido ou já aprovado pelo checkout não muda nada; aprovado de outra tentativa é sinalizado sem alterar o carrinho; recusado libera só a tentativa atual; carrinho inexistente |
| `PaymentResultReconciliationIntegrationTest` | Integração (RabbitMQ e PostgreSQL via Testcontainers) | **Timeout no checkout concluído pelo evento sem nova tentativa do usuário**; evento depois da resposta HTTP e evento duplicado não mudam nada; recusa libera o carrinho; payload inválido e carrinho inexistente vão para a DLQ sem retry; falha temporária é repetida; falha persistente vai para a DLQ depois dos retries |

### Chamadas manuais com arquivos `.http`

A pasta [`http/`](http/) tem os cenários prontos para o **HTTP Client do IntelliJ IDEA**:

| Arquivo | Cenários |
|---|---|
| `01-pre-checkout.http` | Pré-checkout com um ou vários produtos, produto inexistente, lista vazia, campo ausente, slug em branco |
| `02-checkout-success.http` | Crédito aprovado (e tentativa de pagar de novo), débito aprovado, Pix aprovado |
| `03-checkout-errors.http` | Recusa `0002`, meio indisponível, validações de cartão, Pix com cartão, carrinho inexistente, `cartId` inválido, retry após recusa |
| `04-request-errors.http` | JSON malformado, tipo incompatível, corpo vazio, content-type, método HTTP e rota inexistentes |

Como usar:
1. Suba a aplicação.
2. Abra um arquivo `.http`. Cada arquivo declara no topo `@baseUrl = http://localhost:8080`, e não é preciso selecionar ambiente. Se a aplicação estiver em outra porta (ex.: `APP_PORT=8090`), ajuste essa linha.
3. Execute o arquivo inteiro ("Run All") ou requisição por requisição, **na ordem**: cada cenário faz o pré-checkout e guarda o `cartId` automaticamente para as chamadas seguintes.
4. Cada requisição tem asserções (`client.test`), e o resultado aparece na aba de testes do IDE.

> Os scripts de resposta (`> {% ... %}`) usam a sintaxe do HTTP Client da JetBrains. No VS Code (extensão REST Client) as requisições funcionam, mas o `cartId` precisa ser copiado manualmente.

### Simulando sucesso e recusa com `curl`

**1. Pré-checkout**

```bash
curl -s -X POST http://localhost:8080/operations/pre-checkout \
  -H 'Content-Type: application/json' \
  -d '{"products":[{"slug":"premium"}]}'
```

Copie o `cartId` da resposta.

**2a. Sucesso com cartão**: qualquer número válido que **não** termine em `0002`

```bash
curl -s -X POST http://localhost:8080/operations/checkout \
  -H 'Content-Type: application/json' \
  -d '{
    "cartId": "<cartId>",
    "paymentMethod": {
      "name": "Cartão de Crédito",
      "card": {"holderName": "Maria Silva", "number": "4111111111111111", "expiry": "12/30", "cvv": "123"}
    }
  }'
```

**2b. Recusa**: número terminado em `0002` devolve `PAYMENT_DECLINED`

```bash
curl -s -X POST http://localhost:8080/operations/checkout \
  -H 'Content-Type: application/json' \
  -d '{
    "cartId": "<cartId>",
    "paymentMethod": {
      "name": "Cartão de Crédito",
      "card": {"holderName": "Maria Silva", "number": "4000000000000002", "expiry": "12/30", "cvv": "123"}
    }
  }'
```

Depois de uma recusa, o mesmo carrinho pode ser pago de novo, com outro cartão ou outro meio.

**2c. Sucesso com Pix**: sem dados de cartão

```bash
curl -s -X POST http://localhost:8080/operations/checkout \
  -H 'Content-Type: application/json' \
  -d '{"cartId": "<cartId>", "paymentMethod": {"name": "Pix"}}'
```

---

## API

### Catálogo (servido pelo `ms-produtos`)

| slug | Nome | Preço |
|---|---|---|
| `basico` | Plano Básico | 19,90 BRL |
| `premium` | Plano Premium | 39,90 BRL |
| `familia` | Plano Família | 59,90 BRL |

Meios de pagamento (servidos pelo `ms-meios-pagamento`): **Cartão de Crédito**, **Cartão de Débito**, **Pix**.

### `POST /operations/pre-checkout`

Request:

```json
{ "products": [{ "slug": "premium" }] }
```

Response `200`:

```json
{
  "cartId": "d34dd290-bac9-449a-b4df-1e900391d14c",
  "products": [
    {
      "slug": "premium",
      "name": "Plano Premium",
      "description": "Assinatura mensal com catálogo completo",
      "price": 39.90,
      "currency": "BRL"
    }
  ],
  "paymentMethods": [
    { "name": "Cartão de Crédito" },
    { "name": "Cartão de Débito" },
    { "name": "Pix" }
  ]
}
```

### `POST /operations/checkout`

Request com cartão:

```json
{
  "cartId": "d34dd290-bac9-449a-b4df-1e900391d14c",
  "paymentMethod": {
    "name": "Cartão de Crédito",
    "card": {
      "holderName": "Maria Silva",
      "number": "4111111111111111",
      "expiry": "12/30",
      "cvv": "123"
    }
  }
}
```

Request com Pix (sem `card`):

```json
{
  "cartId": "d34dd290-bac9-449a-b4df-1e900391d14c",
  "paymentMethod": { "name": "Pix" }
}
```

O `paymentMethod.name` deve ser um dos nomes devolvidos no pré-checkout daquele carrinho. A comparação ignora maiúsculas e minúsculas e espaços nas pontas.

Response `200`:

```json
{
  "cartId": "d34dd290-bac9-449a-b4df-1e900391d14c",
  "status": "APROVADO",
  "paidAt": "2026-11-13T05:43:14.715154762Z",
  "payment": {
    "method": "Cartão de Crédito",
    "lastDigits": "1111",
    "amount": 39.90,
    "currency": "BRL"
  },
  "products": [
    { "slug": "premium", "name": "Plano Premium", "price": 39.90 }
  ]
}
```

No **Pix**, `payment.lastDigits` traz o código Pix simulado (ex.: `PIX-3F9A1C2B`).

---

## Contrato de erro

**Todo** erro, seja de negócio, de validação ou de protocolo, devolve o mesmo objeto:

```json
{
  "displayType": "BLOCK",
  "errorCode": "PAYMENT_DECLINED",
  "cartId": "d34dd290-bac9-449a-b4df-1e900391d14c",
  "frontendError": {
    "code": "P-1001",
    "title": "Pagamento não aprovado",
    "description": "Não foi possível concluir o pagamento. Tente novamente ou escolha outro meio.",
    "primaryButton": { "label": "Tentar novamente", "url": "RETRY" },
    "secondaryButton": { "label": "Trocar meio de pagamento", "url": "/checkout/pagamento" }
  }
}
```

- `primaryButton` está sempre presente. `secondaryButton` é opcional e vem `null` quando não se aplica.
- `cartId` vem preenchido quando o erro se refere a um carrinho conhecido. Caso contrário, vem `null`.
- `displayType`:
  - **`BLOCK`**: o usuário não consegue resolver na tela atual (carrinho inexistente, já pago, recusa, request inválido).
  - **`INTERVENTION`**: o usuário pode corrigir os dados e tentar de novo (meio de pagamento indisponível, cartão inválido).

| errorCode | HTTP | displayType | frontendError.code | Quando |
|---|---|---|---|---|
| `INVALID_REQUEST` | 400 | BLOCK | P-1000 | Campos obrigatórios ausentes, lista de produtos vazia, `cartId` que não é UUID |
| `PAYMENT_DECLINED` | 402 | BLOCK | P-1001 | Cartão terminado em `0002` |
| `CART_NOT_FOUND` | 404 | BLOCK | P-1002 | `cartId` não foi criado no pré-checkout |
| `DUPLICATE_PAYMENT` | 409 | BLOCK | P-1003 | Carrinho já aprovado ou com pagamento em andamento |
| `PAYMENT_METHOD_NOT_AVAILABLE` | 422 | INTERVENTION | P-1004 | Meio não devolvido no pré-checkout daquele carrinho |
| `PRODUCT_NOT_FOUND` | 404 | BLOCK | P-1005 | Slug inexistente no catálogo |
| `INVALID_CARD` | 422 | INTERVENTION | P-1006 | Dados de cartão ausentes ou inválidos, ou cartão enviado no Pix |
| `INVALID_JSON` | 400 | BLOCK | P-1007 | JSON malformado, corpo vazio, tipo incompatível |
| `UNSUPPORTED_MEDIA_TYPE` | 415 | BLOCK | P-1008 | `Content-Type` diferente de `application/json` |
| `METHOD_NOT_ALLOWED` | 405 | BLOCK | P-1009 | Método HTTP não suportado na rota |
| `RESOURCE_NOT_FOUND` | 404 | BLOCK | P-1010 | Rota inexistente |
| `PRODUCT_CATALOG_UNAVAILABLE` | 503 | BLOCK | P-1011 | `ms-produtos` fora do ar, com timeout, respondendo 5xx, payload vazio ou circuito aberto |
| `PAYMENT_METHODS_UNAVAILABLE` | 503 | BLOCK | P-1012 | `ms-meios-pagamento` fora do ar, com timeout, respondendo erro, payload vazio ou circuito aberto |
| `TOO_MANY_REQUESTS` | 429 | BLOCK | P-1013 | Limite de requisições do checkout excedido |
| `PAYMENT_SERVICE_UNAVAILABLE` | 503 | BLOCK | P-1014 | `ms-payment` inacessível (conexão recusada, timeout de conexão, circuito aberto) ou rejeitou a requisição (4xx). O pagamento **certamente não foi processado**: o carrinho volta para `PENDING` e o usuário pode tentar de novo |
| `PAYMENT_NOT_CONFIRMED` | 503 | BLOCK | P-1015 | A requisição chegou ao `ms-payment`, mas não houve resposta válida (timeout de leitura, 5xx, resposta vazia). O pagamento **pode ter sido processado**: o carrinho fica em `PROCESSING` até o evento do resultado chegar do `ms-payment`, e uma nova tentativa reenvia a mesma chave, evitando cobrança dupla |
| `UNEXPECTED_ERROR` | 500 | BLOCK | P-1999 | Falha inesperada (o detalhe vai só para o log) |

---

## Regras de negócio

- O checkout só aceita `cartId` criado no pré-checkout.
- Os meios disponíveis vêm do `ms-meios-pagamento` no pré-checkout e ficam **registrados no carrinho**. O checkout não consulta o microsserviço de novo.
- O meio de pagamento deve ser um dos devolvidos para **aquele** carrinho. Essa validação é do BFF, não do `ms-meios-pagamento`.
- Meio com tipo que o BFF não sabe processar não é oferecido (é ignorado com log de aviso).
- Se nenhum meio estiver disponível, o pré-checkout devolve `INVALID_REQUEST`.
- Produto inexistente no pré-checkout devolve `PRODUCT_NOT_FOUND`.
- Cartão com número terminado em `0002` é recusado (`PAYMENT_DECLINED`). Após a recusa, o carrinho volta a aceitar pagamento.
- Carrinho aprovado não pode ser pago de novo (`DUPLICATE_PAYMENT`). Duas requisições simultâneas para o mesmo carrinho também são barradas: o carrinho passa atomicamente por `PENDING → PROCESSING → APPROVED`.
- O valor cobrado é a soma dos preços dos produtos do carrinho.
- Validação de cartão (meios Crédito e Débito):

  | Campo | Regra |
  |---|---|
  | `holderName` | Obrigatório |
  | `number` | 13 a 19 dígitos; espaços e hífens são ignorados |
  | `expiry` | `MM/YY` ou `MM/YYYY`, e não vencido |
  | `cvv` | 3 ou 4 dígitos |

- Pix **não** aceita o objeto `card`.

---

## Arquitetura

Arquitetura hexagonal (Ports & Adapters). As dependências apontam sempre para dentro: `infrastructure → application → domain`.

```
src/main/java/com/elciocestari/checkoutbff
├── domain/                     # Regras e conceitos de negócio (Java puro)
│   ├── models/                 # Cart, Product, PaymentMethod, PaymentCard, ...
│   ├── exceptions/             # Erros de negócio
│   └── ports/outbound/         # O que o núcleo precisa do mundo externo
│                               #   ProductCatalogPort, PaymentMethodsPort,
│                               #   PaymentProcessorPort, CartRepositoryPort
├── application/                # Casos de uso (Java puro)
│   ├── ports/inbound/          # Contratos de entrada: CheckoutUseCase, PreCheckoutUseCase, ReconcilePaymentUseCase
│   ├── command/                # Intenções de execução: CheckoutCommand, PreCheckoutCommand, CardInput, PaymentResultCommand
│   ├── result/                 # Saídas dos casos de uso: CheckoutResult, PreCheckoutResult, ReconciliationOutcome
│   └── usecase/                # CheckoutService, PreCheckoutService, PaymentReconciliationService
└── infrastructure/             # Spring e detalhes técnicos
    ├── adapters/inbound/rest/  # Controller, DTOs HTTP, GlobalExceptionHandler
    ├── adapters/inbound/messaging/ # Consumidor dos resultados de pagamento do ms-payment (RabbitMQ)
    ├── adapters/outbound/
    │   ├── clients/
    │   │   ├── mspayment/      # Cliente HTTP do ms-payment (adapter, DTOs, propriedades)
    │   │   ├── msprodutos/     # Cliente HTTP do ms-produtos (adapter, DTO, propriedades)
    │   │   └── msmeiospagamento/ # Cliente HTTP do ms-meios-pagamento (adapter, DTO, propriedades)
    │   └── persistence/        # Carrinhos no PostgreSQL (JpaCartRepository, entidade e repositório Spring Data)
    └── config/                 # Casos de uso como beans, clientes HTTP, topologia RabbitMQ, Clock, TraceIdFilter
```

Responsabilidades por tipo de objeto:

| Tipo | Onde | Papel |
|---|---|---|
| Request/Response DTO | `infrastructure/.../rest/dto` | Contrato HTTP com o frontend |
| Command | `application/command` | Pedido de execução de um caso de uso |
| Result | `application/result` | Saída de um caso de uso |
| Domain model | `domain/models` | Conceitos e regras de negócio |

O controller converte o Request DTO em Command e o Result em Response DTO. `domain` e `application` não dependem de Spring, Jackson nem de DTOs HTTP.

> O uso de Commands é só uma forma de representar a entrada dos casos de uso. O projeto **não** adota CQRS.

**Separação BFF / clientes externos / regra de checkout:**
- **BFF**: o adapter REST adapta o contrato para o frontend e traduz erros para o `frontendError`.
- **Clientes externos**: implementações das portas de saída em `adapters/outbound/clients`, todas por HTTP (`ms-produtos`, `ms-meios-pagamento` e `ms-payment`).
- **Regra de checkout**: fica só em `application/usecase`.

---

## Segurança de dados de cartão

- O número completo e o CVV **nunca são persistidos nem logados**.
- Esses dados só existem durante a requisição, no `CardInput`. O caso de uso valida o cartão e o converte em `PaymentCard`, que guarda só o titular, os 4 últimos dígitos e a validade.
- O carrinho guardado não contém dados de cartão.
- O `toString()` dos objetos com dados brutos (`CardRequest`, `CardInput`) é mascarado.
- Para o `ms-payment` vão só os **4 últimos dígitos** do cartão, além de carrinho, valor, moeda e meio. Número completo, CVV, titular e validade **não saem do BFF**. A validação do cartão continua no BFF.

---

## Observabilidade

- Toda resposta traz o cabeçalho **`X-Trace-Id`**. O mesmo id aparece nos logs (`[traceId=...]`).
- Erros inesperados são logados com stack trace. O cliente recebe só o contrato de erro.

---

## Resiliência

### Health checks (Spring Boot Actuator)

Só o endpoint `health` é exposto. Os demais (`env`, `beans`, `info`, ...) devolvem `404 RESOURCE_NOT_FOUND`.

| Endpoint | Uso |
|---|---|
| `GET /actuator/health` | Estado geral |
| `GET /actuator/health/liveness` | O processo está vivo? (reiniciar se `DOWN`) |
| `GET /actuator/health/readiness` | Pode receber tráfego? |

```bash
curl -s http://localhost:8080/actuator/health
# {"groups":["liveness","readiness"],"status":"UP"}
curl -s http://localhost:8080/actuator/health/readiness
# {"status":"UP"}
```

- `show-details` e `show-components` estão em `never`: a resposta traz só o `status`, sem nomes de componentes, versões ou detalhes de infraestrutura.
- **Liveness não depende de nenhum serviço externo.** Se dependesse, uma queda do `ms-produtos` faria o orquestrador reiniciar o BFF sem motivo.
- **Readiness não inclui os microsserviços.** Sem o `ms-payment`, o pré-checkout continua funcionando; sem o `ms-produtos` ou o `ms-meios-pagamento`, o checkout de carrinhos já criados continua funcionando, porque os meios ficam no carrinho. Tirar o BFF do tráfego por causa de um microsserviço bloquearia operações que funcionariam. A falha de dependência é tratada por requisição, com 503 e circuit breaker.
- **Readiness e health não incluem o RabbitMQ** (`management.health.rabbit.enabled: false`). O checkout não depende do broker: sem ele, só a reconciliação por eventos fica parada, e as mensagens esperam na fila (ou na outbox do `ms-payment`) até ele voltar.
- **Readiness inclui o banco do BFF** (`readinessState,db`). Os carrinhos ficam no PostgreSQL, então sem ele nem o pré-checkout nem o checkout funcionam. Com o banco fora do ar, a readiness vai para `DOWN` (503), mas a liveness continua `UP`: o container não é reiniciado e volta a ficar pronto quando o banco retorna.

### Circuit breaker (Resilience4j)

Cada integração HTTP tem o seu próprio circuit breaker, aplicado com a anotação `@CircuitBreaker` no método do adapter (starter `resilience4j-spring-boot4` + AOP). Os casos de uso não sabem que ele existe:

```java
@CircuitBreaker(name = "ms-meios-pagamento", fallbackMethod = "circuitOpen")
public List<PaymentMethod> findAvailable() { /* chamada HTTP */ }

// só é chamado com o circuito aberto: não devolve dados, só traduz para a exceção que já existe
private List<PaymentMethod> circuitOpen(CallNotPermittedException exception) {
    throw new PaymentMethodsUnavailableException(exception);
}
```

A configuração de cada circuito fica em `resilience4j.circuitbreaker.instances.<nome>` no `application.yaml`.

- **CLOSED**: as chamadas passam normalmente e o resultado entra na janela de monitoramento.
- **OPEN**: quando a taxa de falhas atinge o limite, o circuito abre. As chamadas falham na hora, **sem chegar ao microsserviço**, e viram o mesmo erro de indisponibilidade de sempre (`503 PRODUCT_CATALOG_UNAVAILABLE`, `503 PAYMENT_METHODS_UNAVAILABLE` ou, no `ms-payment`, `503 PAYMENT_SERVICE_UNAVAILABLE` com o carrinho liberado, porque nada foi cobrado).
- **HALF_OPEN**: depois do tempo de espera, algumas chamadas de teste são liberadas. Se derem certo, o circuito fecha; se falharem, abre de novo.

O que conta como falha: erro de conexão, timeout, 5xx e payload vazio. No `ms-meios-pagamento`, também 4xx. **O 404 do `ms-produtos` (produto inexistente) é uma resposta válida e não abre o circuito**, então continua devolvendo `404 PRODUCT_NOT_FOUND`.

O `fallbackMethod` recebe só `CallNotPermittedException` (circuito aberto) e não inventa dados: sem catálogo ou sem meios de pagamento, o pré-checkout falha com 503 em vez de montar um carrinho que pode não refletir a realidade. As demais falhas seguem o caminho normal. Com o circuito aberto, o log de erro do BFF mostra a causa `CallNotPermittedException: CircuitBreaker 'ms-meios-pagamento' is OPEN`.

Configuração (cada integração tem as suas variáveis; troque `MS_PRODUTOS` por `MS_MEIOS_PAGAMENTO` ou `MS_PAYMENT` para as outras):

| Variável | Padrão | Significado |
|---|---|---|
| `MS_PRODUTOS_CB_FAILURE_RATE_THRESHOLD` | `50` | % de falhas que abre o circuito |
| `MS_PRODUTOS_CB_SLIDING_WINDOW_SIZE` | `10` | Quantas chamadas recentes são avaliadas |
| `MS_PRODUTOS_CB_MINIMUM_NUMBER_OF_CALLS` | `5` | Chamadas mínimas antes de avaliar a taxa |
| `MS_PRODUTOS_CB_WAIT_DURATION_IN_OPEN_STATE` | `10s` | Tempo em OPEN antes de ir para HALF_OPEN |
| `MS_PRODUTOS_CB_PERMITTED_CALLS_IN_HALF_OPEN_STATE` | `2` | Chamadas de teste em HALF_OPEN |

Os timeouts HTTP (conexão `2s`, leitura `3s`) foram mantidos e continuam configuráveis (`*_CONNECT_TIMEOUT`, `*_READ_TIMEOUT`). Eles definem quanto uma chamada lenta pode esperar; o circuit breaker evita que essa espera se repita enquanto o serviço estiver fora.

Exemplo com o `ms-meios-pagamento` fora do ar (antes e depois de o circuito abrir, a resposta é a mesma; com ele aberto, ela vem na hora):

```http
POST /operations/pre-checkout
{"products":[{"slug":"premium"}]}

HTTP/1.1 503
{
  "displayType": "BLOCK",
  "errorCode": "PAYMENT_METHODS_UNAVAILABLE",
  "cartId": null,
  "frontendError": {
    "code": "P-1012",
    "title": "Meios de pagamento indisponíveis",
    "description": "Não foi possível carregar os meios de pagamento agora. Tente novamente em instantes.",
    "primaryButton": { "label": "Tentar novamente", "url": "RETRY" },
    "secondaryButton": null
  }
}
```

### Rate limiting do checkout

`POST /operations/checkout` aceita no máximo **100 requisições por minuto** nesta instância, somando todos os clientes. O limite usa a anotação `@RateLimiter` do Resilience4j, a mesma biblioteca do circuit breaker:

```java
@PostMapping("/checkout")
@RateLimiter(name = "checkout")
public CheckoutResponse checkout(@RequestBody CheckoutRequest request) { ... }
```

A requisição excedente recebe `RequestNotPermitted` antes de o método rodar: ela não consulta o carrinho e não chega ao `ms-payment`. O `GlobalExceptionHandler` converte essa exceção no contrato de erro. Os demais endpoints (pré-checkout, Actuator) não têm limite.

| Variável | Padrão | Significado |
|---|---|---|
| `RATE_LIMIT_CHECKOUT_LIMIT` | `100` | Requisições permitidas por período (`limit-for-period`) |
| `RATE_LIMIT_CHECKOUT_WINDOW` | `1m` | Período em que as permissões são renovadas (`limit-refresh-period`: `30s`, `1m`, `1h`, ...) |

`timeout-duration` é `0s`: sem permissão disponível, a requisição é recusada na hora em vez de ficar esperando.

```http
POST /operations/checkout   (101ª requisição no mesmo minuto)

HTTP/1.1 429
{
  "displayType": "BLOCK",
  "errorCode": "TOO_MANY_REQUESTS",
  "cartId": null,
  "frontendError": {
    "code": "P-1013",
    "title": "Muitas tentativas",
    "description": "Você fez muitas tentativas em pouco tempo. Aguarde e tente novamente.",
    "primaryButton": { "label": "Tentar novamente", "url": "RETRY" },
    "secondaryButton": null
  }
}
```

**Limitações:**
- O limite é **global, não por cliente**. Um único cliente pode consumir todas as permissões e bloquear os demais. Para proteger contra um cliente específico, seria preciso um limite por chave (IP ou usuário), por exemplo com Bucket4j.
- Não há cabeçalho `Retry-After`: a exceção do Resilience4j não informa quanto falta para renovar as permissões. O botão `RETRY` cobre o caso no frontend.
- O limitador fica **em memória e é local a cada instância**. Com várias réplicas, o limite efetivo vira `limite × réplicas`.
- **Rate limit não é idempotência.** Ele limita volume; a proteção contra pagamento duplicado continua sendo a transição atômica do carrinho (`DUPLICATE_PAYMENT`).

---

## Decisões e limitações

- **Carrinhos no PostgreSQL**: `JpaCartRepository` implementa `CartRepositoryPort` com Spring Data JPA, e o esquema vem das migrations do Flyway (`db/migration`). Os produtos ficam copiados no carrinho no momento do pré-checkout, sem chave estrangeira para o catálogo, que está em outro banco. A posição de cada item é guardada, então a ordem é mantida e o mesmo produto pode aparecer mais de uma vez. Só o **status** do pagamento é persistido: meio escolhido, data e últimos dígitos aparecem só na resposta. Número completo e CVV nunca são gravados.
- **Concorrência no checkout**: `claimPayment` é um único `UPDATE ... WHERE status = 'PENDING'`. O PostgreSQL bloqueia a linha, então entre checkouts simultâneos do mesmo carrinho só um muda o status e os demais recebem `DUPLICATE_PAYMENT`. Cada operação do repositório é uma transação curta. O caso de uso **não** é transacional de propósito: nenhuma transação fica aberta durante a chamada ao `ms-payment`, e o claim já está gravado e visível para as outras requisições antes do pagamento.
- **Carrinho em `PROCESSING` com resultado desconhecido** (timeout, queda do BFF, falha ao gravar a aprovação): é concluído pelo evento de resultado publicado pelo `ms-payment` (veja [Reconciliação](#reconciliação-de-pagamentos-por-eventos-rabbitmq)) ou, antes disso, por uma nova tentativa do usuário com a mesma chave. Continua em `PROCESSING` só se o `ms-payment` nunca recebeu a tentativa (BFF caiu entre o claim e a chamada) ou caiu durante a chamada ao gateway; nesses casos não há evento, e a nova tentativa do usuário reenvia a mesma chave sem risco de cobrança dupla.
- **Sem expiração de carrinho**: carrinhos antigos ficam no banco.
- **Catálogo via HTTP**: `MsProdutosProductCatalogAdapter` implementa `ProductCatalogPort` com `RestClient` e circuit breaker. 404 vira produto inexistente; qualquer outra falha vira `PRODUCT_CATALOG_UNAVAILABLE` (503). Não há retry automático.
- **Meios de pagamento via HTTP**: `MsMeiosPagamentoPaymentMethodsAdapter` implementa `PaymentMethodsPort` com `RestClient`. Qualquer falha vira `PAYMENT_METHODS_UNAVAILABLE` (503). O contrato traz `name` e `type`; o `type` é traduzido para o `PaymentMethodType` do BFF, que decide se o meio exige cartão. O frontend continua recebendo só o `name`.
- **Pagamento no `ms-payment`**: `MsPaymentPaymentProcessorAdapter` implementa `PaymentProcessorPort` com `RestClient` (sobre o `HttpClient` do JDK) e circuit breaker. O valor e a moeda vêm do carrinho gravado, nunca do frontend. Recusa é um resultado normal (`status: DECLINED`), não um erro.
- **Falha na chamada ao `ms-payment`**: o adapter separa o que **certamente não foi cobrado** (conexão recusada, timeout de conexão, host desconhecido, circuito aberto, 4xx), caso em que o carrinho volta para `PENDING`, do que **pode ter sido cobrado** (timeout de leitura, 5xx, resposta vazia), caso em que o carrinho fica em `PROCESSING`. O `HttpClient` do JDK foi escolhido para esse cliente porque informa o timeout de conexão com uma exceção própria (`HttpConnectTimeoutException`), sem depender do texto da mensagem.
- **Divergência entre BFF e `ms-payment`**: se o `ms-payment` concluir depois de o BFF desistir (timeout de leitura), o carrinho fica em `PROCESSING` só até o evento do resultado chegar, normalmente em menos de 1 segundo.
- **O BFF só consome eventos**: quem cobra e registra o resultado é o `ms-payment`, então os eventos de pagamento são dele. O BFF não publica eventos.

### Reconciliação de pagamentos por eventos (RabbitMQ)

O checkout continua **síncrono**: a resposta HTTP do `ms-payment` decide a resposta ao frontend. O evento é a garantia de que o resultado chega ao carrinho mesmo quando essa resposta se perde.

```
ms-payment ──outbox──► exchange "payments" (topic) ──payment.*──► fila "bff.payment-results" ──► PaymentResultListener
                                                                     │ rejeitada                    └► PaymentReconciliationService
                                                                     ▼
                                              "bff.payment-results.dlx" ──► "bff.payment-results.dlq"
```

- **Contrato:** `PaymentApproved` / `PaymentDeclined` com `cartId`, `idempotencyKey`, `status`, valor e horário, descrito no [README do ms-payment](../ms-payment/README.md#eventos-rabbitmq). Sem nenhum dado de cartão.
- **Aplicação por chave**, com as mesmas transições condicionais do checkout:

| Evento | Carrinho | Efeito (`ReconciliationOutcome`) |
|---|---|---|
| Aprovado | `PROCESSING` com a mesma chave | Vai para `APPROVED` (`APPROVED`) |
| Aprovado | Já `APPROVED` com a mesma chave (a resposta HTTP chegou antes) | Nada (`ALREADY_APPROVED`) |
| Aprovado | Outra chave ou `PENDING` | Nada; log de erro para análise manual, possível estorno (`CHARGED_WITHOUT_ATTEMPT`) |
| Recusado | `PROCESSING` com a mesma chave | Volta para `PENDING` (`RELEASED`) |
| Recusado | Outra chave (tentativa antiga) | Nada (`STALE`) |

- **Idempotente:** a entrega é *at-least-once*, e o mesmo evento pode chegar mais de uma vez ou depois da resposta HTTP sem efeito colateral. Checkout e consumidor do mesmo carrinho ao mesmo tempo também são seguros, porque os dois usam os mesmos `UPDATE` condicionais.
- **Falhas:** payload inválido ou carrinho inexistente nunca vão dar certo e vão direto para a DLQ. Qualquer outro erro (ex.: banco fora do ar) é repetido com backoff (`PAYMENT_RESULTS_MAX_RETRIES`) e, se persistir, vai para a DLQ. As mensagens da DLQ ficam visíveis no painel do RabbitMQ (`http://localhost:15672`).
- **Topologia:** o BFF declara a fila, a DLQ e o binding; a exchange é do `ms-payment` e é declarada pelos dois com os mesmos argumentos. Tudo é declarado na primeira conexão com o broker, e o BFF sobe sem ele.
- **Erros inesperados devolvem 500**, no mesmo contrato de erro. Todos os erros de request e de negócio são 4xx. As indisponibilidades de dependências (`P-1011`, `P-1012`, `P-1014`, `P-1015`) usam 503.
- **Sem algoritmo de Luhn** na validação do cartão, para que qualquer número terminado em `0002` simule a recusa.

### Próximos passos possíveis

- Usar Redis como cache do catálogo, com um decorator de `ProductCatalogPort`.
- Reprocessamento da DLQ (hoje manual, pelo painel do RabbitMQ) e alerta para `CHARGED_WITHOUT_ATTEMPT`.
- Rate limit por cliente (IP ou usuário) e distribuído entre réplicas, por exemplo com Bucket4j + Redis.
