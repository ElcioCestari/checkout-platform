# Checkout BFF

BFF (Backend for Frontend) de checkout de assinaturas em Spring Boot. Expõe duas operações para o frontend:

- **Pré-checkout**: monta o carrinho com os produtos escolhidos e devolve os meios de pagamento disponíveis.
- **Checkout**: cobra o carrinho (cobrança **simulada**, sem gateway real) e devolve o comprovante.

Os produtos vêm do microsserviço [`ms-produtos`](../ms-produtos) e os meios de pagamento do [`ms-meios-pagamento`](../ms-meios-pagamento), ambos consultados por HTTP. O gateway de pagamento ainda é simulado (mock). Todos são consumidos por interfaces próprias (ports), e nenhum dado de produto ou pagamento fica fixo no controller.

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
- [Decisões e limitações](#decisões-e-limitações)

---

## Requisitos

| Forma de execução | Requisito |
|---|---|
| Local | Java 21 ou superior (o Maven vem pelo wrapper `./mvnw`) |
| Docker | Docker e Docker Compose. Não precisa de Java na máquina |

Stack: Java 21 · Spring Boot 4 (Web MVC) · JUnit 5 · Mockito · Docker.

---

## Como subir

O pré-checkout depende do `ms-produtos` e do `ms-meios-pagamento`. Sem eles, o BFF sobe normalmente, mas o pré-checkout devolve `503 PRODUCT_CATALOG_UNAVAILABLE` ou `503 PAYMENT_METHODS_UNAVAILABLE`. O checkout não consulta o `ms-meios-pagamento`: usa os meios registrados no carrinho.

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

### Com Docker Compose

O compose fica em `infrastructure/` e sobe o BFF junto com o `ms-produtos` e o `ms-meios-pagamento`. Veja o [README da raiz](../README.md#executando-as-três-aplicações-juntas).

### Com Docker (sem Compose)

```bash
docker build -t checkout-bff .
docker run --rm -p 8080:8080 checkout-bff
```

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
./mvnw test
```

| Suíte | Tipo | O que cobre |
|---|---|---|
| `MsProdutosProductCatalogAdapterTest` | Unitário (`MockRestServiceServer`) | Mapeamento do DTO do `ms-produtos`, 404 → produto inexistente, 5xx/falha de conexão/payload vazio → catálogo indisponível |
| `MsMeiosPagamentoPaymentMethodsAdapterTest` | Unitário (`MockRestServiceServer`) | Mapeamento do DTO do `ms-meios-pagamento`, tipo desconhecido ignorado, lista vazia, 4xx/5xx/falha de conexão/payload vazio → meios indisponíveis |
| `PreCheckoutServiceTest` | Unitário (Mockito) | Criação do carrinho com os meios oferecidos, produto inexistente, meios indisponíveis ou vazios sem criar carrinho |
| `CheckoutServiceTest` | Unitário (Mockito) | Aprovação, recusa com liberação do carrinho, meio indisponível, pagamento duplicado, validações de cartão e envio apenas de dados sanitizados ao gateway |
| `CheckoutBffApplicationTests` | Integração (`@SpringBootTest` + MockMvc) | Contratos HTTP de sucesso (crédito, débito e Pix), recusa, duplicidade, meio não oferecido, produto inexistente, catálogo e meios de pagamento indisponíveis, checkout usando os meios do carrinho com o `ms-meios-pagamento` fora do ar e erros de protocolo. Usa versões falsas dos microsserviços (`FakeMsProdutosServer` e `FakeMsMeiosPagamentoServer`, `HttpServer` do JDK), então não precisa dos serviços reais rodando |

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
| `PRODUCT_CATALOG_UNAVAILABLE` | 503 | BLOCK | P-1011 | `ms-produtos` fora do ar, com timeout, respondendo 5xx ou payload vazio |
| `PAYMENT_METHODS_UNAVAILABLE` | 503 | BLOCK | P-1012 | `ms-meios-pagamento` fora do ar, com timeout, respondendo erro ou payload vazio |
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
│                               #   PaymentGatewayPort, CartRepositoryPort, EventPublisherPort
├── application/                # Casos de uso (Java puro)
│   ├── ports/inbound/          # Contratos de entrada: CheckoutUseCase, PreCheckoutUseCase
│   ├── command/                # Intenções de execução: CheckoutCommand, PreCheckoutCommand, CardInput
│   ├── result/                 # Saídas dos casos de uso: CheckoutResult, PreCheckoutResult
│   └── usecase/                # CheckoutService, PreCheckoutService
└── infrastructure/             # Spring e detalhes técnicos
    ├── adapters/inbound/rest/  # Controller, DTOs HTTP, GlobalExceptionHandler
    ├── adapters/outbound/
    │   ├── clients/            # Mock do gateway de pagamento
    │   │   ├── msprodutos/     # Cliente HTTP do ms-produtos (adapter, DTO, propriedades)
    │   │   └── msmeiospagamento/ # Cliente HTTP do ms-meios-pagamento (adapter, DTO, propriedades)
    │   ├── persistence/        # Repositório de carrinhos em memória
    │   └── events/             # Publicação assíncrona do evento de pagamento aprovado
    └── config/                 # Casos de uso como beans, clientes HTTP, Clock, TraceIdFilter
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
- **Clientes externos**: implementações das portas de saída em `adapters/outbound/clients`. Para trocar um mock por um cliente HTTP real, basta uma nova implementação da porta.
- **Regra de checkout**: fica só em `application/usecase`.

---

## Segurança de dados de cartão

- O número completo e o CVV **nunca são persistidos nem logados**.
- Esses dados só existem durante a requisição, no `CardInput`. O caso de uso valida o cartão e o converte em `PaymentCard`, que guarda só o titular, os 4 últimos dígitos e a validade.
- O carrinho guardado não contém dados de cartão.
- O `toString()` dos objetos com dados brutos (`CardRequest`, `CardInput`) é mascarado.
- O gateway simulado recebe apenas o `PaymentCard` sanitizado.

---

## Observabilidade

- Toda resposta traz o cabeçalho **`X-Trace-Id`**. O mesmo id aparece nos logs (`[traceId=...]`), inclusive nos logs do processamento assíncrono do evento de pagamento aprovado.
- Erros inesperados são logados com stack trace. O cliente recebe só o contrato de erro.

---

## Decisões e limitações

- **Armazenamento em memória**: carrinhos e status de pagamento se perdem ao reiniciar. Não há expiração de carrinho.
- **Catálogo via HTTP**: `MsProdutosProductCatalogAdapter` implementa `ProductCatalogPort` com `RestClient`. 404 vira produto inexistente; qualquer outra falha vira `PRODUCT_CATALOG_UNAVAILABLE` (503). Não há retry nem circuit breaker nesta etapa.
- **Meios de pagamento via HTTP**: `MsMeiosPagamentoPaymentMethodsAdapter` implementa `PaymentMethodsPort` com `RestClient`. Qualquer falha vira `PAYMENT_METHODS_UNAVAILABLE` (503). O contrato traz `name` e `type`; o `type` é traduzido para o `PaymentMethodType` do BFF, que decide se o meio exige cartão. O frontend continua recebendo só o `name`.
- **Gateway simulado**: o gateway de pagamento ainda é um mock em `adapters/outbound/clients`.
- **Evento de pagamento aprovado**: publicado de forma assíncrona como evento da aplicação (Spring) e consumido por um listener que só faz log. É o ponto de extensão para um broker (RabbitMQ/Kafka).
- **Erros inesperados devolvem 500**, no mesmo contrato de erro. Todos os erros de request e de negócio são 4xx.
- **Sem algoritmo de Luhn** na validação do cartão, para que qualquer número terminado em `0002` simule a recusa.

### Próximos passos possíveis

- Persistir carrinhos em PostgreSQL ou MongoDB, implementando `CartRepositoryPort`.
- Usar Redis como cache do catálogo, com um decorator de `ProductCatalogPort`.
- Publicar o evento de pagamento aprovado em RabbitMQ ou Kafka, implementando `EventPublisherPort`.
- Adicionar Spring Boot Actuator para healthcheck no Docker Compose.
