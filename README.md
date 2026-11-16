# Checkout Platform

Monorepo da plataforma de checkout de assinaturas. Reúne aplicações Spring Boot **independentes**: cada uma tem seu próprio `pom.xml`, Maven Wrapper, Dockerfile e testes. Não há projeto Maven multimódulo nem classes Java compartilhadas entre elas. A comunicação é por HTTP e, para os resultados de pagamento, por eventos no RabbitMQ.

## Arquitetura

```
                                          GET /products/{slug}   ┌──────────────────────┐
                                       ┌────────────────────────▶│     ms-produtos      │──┐
                                       │                         │  :8081 · catálogo    │  │
             ┌──────────────┐          │                         └──────────────────────┘  │
 Frontend ──▶│ bff-checkout │──────────┤  GET /payment-methods   ┌──────────────────────┐  │
             │    :8080     │          ├────────────────────────▶│  ms-meios-pagamento  │  │
             └──────┬───────┘          │                         │  :8082 · meios       │  │
                    │                  │  POST /payments         ┌──────────────────────┐  │
                    │                  └────────────────────────▶│      ms-payment      │──┤
                    │                                            │  :8083 · pagamento   │  │
                    │                                            └──────────────────────┘  │
                    │              ┌───────────────────────────────────────────────────┐  │
                    └─────────────▶│ PostgreSQL :5432 — um banco por aplicação:        │◀─┘
                                   │ checkout_bff · ms_produtos · ms_payment           │
                                   └───────────────────────────────────────────────────┘
 Frontend → BFF: POST /operations/pre-checkout, POST /operations/checkout
 BFF: orquestração, carrinho e seu estado, meios oferecidos por carrinho,
      validação do meio escolhido, contrato de erro
 ms-payment: gateway simulado (recusa do final 0002, código Pix) e registro das tentativas

 Resultados de pagamento (assíncrono, além da resposta HTTP):
 ms-payment ──outbox──▶ RabbitMQ :5672 (exchange payments) ──▶ bff-checkout (fila bff.payment-results)
```

| Aplicação | Responsabilidade | Arquitetura | Porta |
|---|---|---|---|
| [`bff-checkout`](bff-checkout) | Orquestra o pré-checkout e o checkout para o frontend: monta o carrinho com os produtos do `ms-produtos` e os meios do `ms-meios-pagamento`, registra os meios oferecidos em cada carrinho, valida o pagamento, delega a cobrança ao `ms-payment`, controla o estado do carrinho e traduz erros para o contrato do frontend | Hexagonal (ports & adapters) | 8080 |
| [`ms-produtos`](ms-produtos) | Dono dos dados do catálogo de produtos. Expõe a consulta de produto por slug | Camadas (`controller` → `service` → `repository`) | 8081 |
| [`ms-meios-pagamento`](ms-meios-pagamento) | Dono dos meios de pagamento aceitos pela plataforma. Expõe a lista de meios disponíveis | Camadas (`controller` → `service` → `repository`) | 8082 |
| [`ms-payment`](ms-payment) | Processa o pagamento: executa o gateway simulado, decide aprovação ou recusa e registra cada tentativa | Camadas (`controller` → `service` → `gateway`/`repository`) | 8083 |

O BFF acessa cada microsserviço por uma porta de saída, implementada por um adapter HTTP com DTOs próprios:

| Porta (domínio do BFF) | Adapter HTTP | Microsserviço |
|---|---|---|
| `ProductCatalogPort` | `MsProdutosProductCatalogAdapter` | `ms-produtos` |
| `PaymentMethodsPort` | `MsMeiosPagamentoPaymentMethodsAdapter` | `ms-meios-pagamento` |
| `PaymentProcessorPort` | `MsPaymentPaymentProcessorAdapter` | `ms-payment` |

O caso de uso de pré-checkout não conhece HTTP nem os dados internos dos microsserviços.

O `ms-meios-pagamento` só informa quais meios a plataforma aceita. Registrar os meios oferecidos em cada carrinho e validar, no checkout, se o meio escolhido foi oferecido naquele carrinho continua sendo regra do BFF.

O `ms-payment` decide o resultado da cobrança (gateway simulado). O BFF continua dono do carrinho: valida o carrinho e o meio, reserva o pagamento (`PENDING → PROCESSING`), envia ao `ms-payment` o valor calculado a partir do carrinho gravado e atualiza o estado conforme a resposta. O cartão é validado no BFF, e só os **4 últimos dígitos** seguem para o `ms-payment`: número completo e CVV não saem do BFF. Contrato e tratamento de falhas no [README do ms-payment](ms-payment/README.md) e no [README do BFF](bff-checkout/README.md#decisões-e-limitações).

## Mensageria (RabbitMQ)

O checkout continua **síncrono**: o frontend recebe `APROVADO` ou a recusa na própria resposta. Os eventos garantem que o resultado chegue ao carrinho mesmo quando essa resposta se perde (timeout, queda do BFF, falha ao gravar a aprovação), sem o usuário precisar tentar de novo:

1. O `ms-payment` grava o resultado e o evento `PaymentApproved`/`PaymentDeclined` **na mesma transação** (*transactional outbox*) e o publica na exchange `payments` com confirmação do broker.
2. O BFF consome a fila `bff.payment-results` e aplica o resultado ao carrinho pela chave de idempotência da tentativa: conclui o carrinho que ficou em `PROCESSING` e ignora resultados repetidos ou de tentativas antigas.
3. Mensagens que não podem ser aplicadas vão para a DLQ `bff.payment-results.dlq`.

O broker não é necessário para pagar: sem ele, os eventos esperam na outbox e são entregues quando ele voltar. Detalhes no [README do ms-payment](ms-payment/README.md#eventos-rabbitmq) e no [README do BFF](bff-checkout/README.md#reconciliação-de-pagamentos-por-eventos-rabbitmq).

## Persistência (PostgreSQL)

Cada aplicação é dona dos próprios dados e acessa **só o seu banco**. Em desenvolvimento, um único container PostgreSQL hospeda os três bancos, com usuários separados:

| Aplicação | Banco / usuário | O que guarda | Implementação |
|---|---|---|---|
| `bff-checkout` | `checkout_bff` | Carrinhos (`cart`), produtos do carrinho no momento do pré-checkout (`cart_product`) e meios oferecidos (`cart_payment_method`) | `JpaCartRepository` implementa `CartRepositoryPort` |
| `ms-produtos` | `ms_produtos` | Catálogo (`product`) | `JpaProductRepository` implementa `ProductRepository` |
| `ms-payment` | `ms_payment` | Uma linha por tentativa de pagamento, aprovada ou recusada (`payment`), só com os 4 últimos dígitos ou o código Pix, e os eventos a publicar (`payment_outbox`) | `JpaPaymentRepository` implementa `PaymentRepository` |
| `ms-meios-pagamento` | — | Continua em memória nesta etapa | `InMemoryPaymentMethodRepository` |

- **Acesso:** Spring Data JPA. As entidades JPA ficam no pacote de persistência de cada aplicação, separadas dos modelos de domínio. Nenhuma classe de persistência é compartilhada.
- **Esquema:** criado pelas migrations do Flyway de cada aplicação (`src/main/resources/db/migration`), na subida. O Hibernate só valida (`ddl-auto: validate`). O catálogo é inserido por uma migration.
- **Bancos e usuários:** criados por `infrastructure/postgres/init-databases.sh`, na primeira subida do volume. Um usuário não consegue conectar no banco do outro.
- **Dados de cartão:** o número completo e o CVV **nunca** são gravados nem enviados entre serviços. O carrinho guarda só o status do pagamento (`PENDING`, `PROCESSING`, `APPROVED`); o `ms-payment` guarda os 4 últimos dígitos.

## Resiliência

| Mecanismo | Onde | Resumo |
|---|---|---|
| Health checks (Actuator) | As quatro aplicações | Só `health` é exposto: `/actuator/health`, `/actuator/health/liveness` e `/actuator/health/readiness`, sem detalhes internos |
| Circuit breaker (Resilience4j) | BFF, nas chamadas ao `ms-produtos`, ao `ms-meios-pagamento` e ao `ms-payment` | Um circuito por integração, com limites próprios. Aberto, falha na hora com o mesmo 503 de indisponibilidade, sem chamar o serviço. O 404 de produto não abre o circuito |
| Rate limiting (Resilience4j) | BFF, só em `POST /operations/checkout` | `@RateLimiter` com 10 requisições por minuto (configurável), somando todos os clientes. Excedente recebe `429 TOO_MANY_REQUESTS` no contrato de erro, sem executar o checkout |

```bash
curl -s http://localhost:8080/actuator/health/readiness   # BFF
curl -s http://localhost:8081/actuator/health/readiness   # ms-produtos
curl -s http://localhost:8082/actuator/health/readiness   # ms-meios-pagamento
curl -s http://localhost:8083/actuator/health/readiness   # ms-payment
# {"status":"UP"}
```

A liveness e a readiness do BFF **não** dependem dos microsserviços: com eles fora do ar, o BFF continua `UP` e o pré-checkout responde 503. Assim o BFF não é reiniciado nem tirado do tráfego à toa, e o checkout de carrinhos já criados continua funcionando.

O **banco próprio** é diferente: a readiness do BFF e a do `ms-produtos` incluem o PostgreSQL, porque sem ele nenhuma das duas consegue atender. Com o banco fora do ar, a readiness vai para `DOWN` (503) e a liveness continua `UP`, então o container não é reiniciado à toa e volta a ficar pronto sozinho quando o banco retorna.

Limitações: o rate limit é **global**, não por cliente (um cliente abusivo consome o limite de todos); fica em memória e é **local a cada instância** (com várias réplicas, cada uma conta separadamente); e não substitui a proteção contra pagamento duplicado. Configuração, exemplos de resposta e detalhes no [README do BFF](bff-checkout/README.md#resiliência).

## Estrutura do repositório

```
.
├── bff-checkout/            # BFF (Spring Boot, hexagonal) — ver bff-checkout/README.md
│   ├── src/
│   ├── http/                # Coleções .http para testes manuais
│   ├── Dockerfile
│   ├── mvnw, pom.xml
│   └── README.md
├── ms-produtos/             # Microsserviço de produtos — ver ms-produtos/README.md
│   ├── src/
│   ├── Dockerfile
│   ├── mvnw, pom.xml
│   └── README.md
├── ms-meios-pagamento/      # Microsserviço de meios de pagamento — ver ms-meios-pagamento/README.md
│   ├── src/
│   ├── Dockerfile
│   ├── mvnw, pom.xml
│   └── README.md
├── infrastructure/
│   └── docker-compose.yml   # Sobe as três aplicações juntas
└── README.md
```

## Pré-requisitos

| Forma de execução | Requisito |
|---|---|
| Local | Java 21 ou superior (o Maven vem pelo wrapper `./mvnw` de cada aplicação) e um PostgreSQL. O mais simples é subir só o do compose (veja abaixo) |
| Docker | Docker e Docker Compose. Não precisa de Java na máquina |
| Testes | Java 21 e **Docker**: os testes do BFF, do `ms-produtos` e do `ms-payment` usam um PostgreSQL real via Testcontainers, e os do BFF e do `ms-payment` também um RabbitMQ |

Stack: Java 21 · Spring Boot 4.1 (Web MVC, Actuator, Data JPA, AMQP) · PostgreSQL 17 · RabbitMQ 4.1 · Flyway · Resilience4j (BFF) · JUnit 5 · Mockito · Testcontainers · Docker.

## Executando cada aplicação individualmente

O BFF e o `ms-produtos` precisam do PostgreSQL. Suba só o banco do compose, que já cria os dois bancos e usuários e publica a porta 5432:

```bash
docker compose -f infrastructure/docker-compose.yml up -d postgres
```

Os valores padrão de conexão (`localhost:5432`, usuário e senha iguais ao nome do banco) batem com os do compose. Para outro PostgreSQL, use `BFF_DB_URL`, `BFF_DB_USERNAME`, `BFF_DB_PASSWORD` e `MS_PRODUTOS_DB_URL`, `MS_PRODUTOS_DB_USERNAME`, `MS_PRODUTOS_DB_PASSWORD`.

**ms-produtos** (porta 8081):

```bash
cd ms-produtos
./mvnw spring-boot:run
curl -s http://localhost:8081/products/premium
```

**ms-meios-pagamento** (porta 8082):

```bash
cd ms-meios-pagamento
./mvnw spring-boot:run
curl -s http://localhost:8082/payment-methods
```

**ms-payment** (porta 8083, banco `ms_payment`):

```bash
cd ms-payment
./mvnw spring-boot:run
```

**bff-checkout** (porta 8080, procura o `ms-produtos` em `http://localhost:8081`, o `ms-meios-pagamento` em `http://localhost:8082` e o `ms-payment` em `http://localhost:8083`):

```bash
cd bff-checkout
./mvnw spring-boot:run
```

O BFF sobe mesmo sem os microsserviços, mas aí o pré-checkout devolve `503 PRODUCT_CATALOG_UNAVAILABLE` (sem `ms-produtos`) ou `503 PAYMENT_METHODS_UNAVAILABLE` (sem `ms-meios-pagamento`), e o checkout devolve `503 PAYMENT_SERVICE_UNAVAILABLE` (sem `ms-payment`, com o carrinho liberado para nova tentativa).

Para trocar portas ou endereços:

```bash
# microsserviços em outras portas
SERVER_PORT=9091 ./mvnw spring-boot:run   # dentro de ms-produtos
SERVER_PORT=9092 ./mvnw spring-boot:run   # dentro de ms-meios-pagamento
SERVER_PORT=9093 ./mvnw spring-boot:run   # dentro de ms-payment

# BFF em outra porta, apontando para os microsserviços
MS_PRODUTOS_URL=http://localhost:9091 MS_MEIOS_PAGAMENTO_URL=http://localhost:9092 MS_PAYMENT_URL=http://localhost:9093 \
  ./mvnw spring-boot:run -Dspring-boot.run.arguments=--server.port=8090
```

### Pelo IntelliJ

Cada aplicação é um projeto Maven próprio. Se o IntelliJ não mostrar o botão de executar ao lado do `main`, clique com o botão direito no `pom.xml` da aplicação e escolha **Add as Maven Project**. Depois disso, cada `*Application` pode ser executada e depurada individualmente:

| Aplicação | Classe principal |
|---|---|
| `bff-checkout` | `com.elciocestari.checkoutbff.CheckoutBffApplication` |
| `ms-produtos` | `com.elciocestari.msprodutos.MsProdutosApplication` |
| `ms-meios-pagamento` | `com.elciocestari.msmeiospagamento.MsMeiosPagamentoApplication` |
| `ms-payment` | `com.elciocestari.mspayment.MsPaymentApplication` |

## Executando as aplicações juntas

### Localmente (quatro terminais, com o PostgreSQL do compose)

```bash
# terminal 1
cd ms-produtos && ./mvnw spring-boot:run

# terminal 2
cd ms-meios-pagamento && ./mvnw spring-boot:run

# terminal 3
cd ms-payment && ./mvnw spring-boot:run

# terminal 4
cd bff-checkout && ./mvnw spring-boot:run
```

Teste:

```bash
# produto encontrado
curl -s -X POST http://localhost:8080/operations/pre-checkout \
  -H 'Content-Type: application/json' -d '{"products":[{"slug":"premium"}]}'

# produto inexistente → 404 PRODUCT_NOT_FOUND
curl -s -X POST http://localhost:8080/operations/pre-checkout \
  -H 'Content-Type: application/json' -d '{"products":[{"slug":"ultra"}]}'
```

### Com Docker Compose

```bash
docker compose -f infrastructure/docker-compose.yml up -d --build
docker compose -f infrastructure/docker-compose.yml logs -f
docker compose -f infrastructure/docker-compose.yml down
```

O compose sobe seis containers: `postgres`, `rabbitmq`, `ms-produtos`, `ms-meios-pagamento`, `ms-payment` e `checkout-bff`. O painel do RabbitMQ fica em `http://localhost:15672` (usuário e senha `checkout`).

Cada aplicação tem um healthcheck que chama a readiness do Actuator com `curl` (que já vem na imagem `eclipse-temurin:21-jre`), a cada 10s, com timeout de 3s, 3 tentativas e 40s de tolerância na subida. O PostgreSQL usa `pg_isready` e o RabbitMQ, `rabbitmq-diagnostics ping`. Acompanhe com `docker compose -f infrastructure/docker-compose.yml ps`.

Dependências entre containers:
- O BFF, o `ms-produtos` e o `ms-payment` **esperam o PostgreSQL ficar `healthy`** (`service_healthy`). O banco é uma dependência real: o Flyway roda na subida e a aplicação não funciona sem ele.
- O BFF e o `ms-payment` só esperam o RabbitMQ **iniciar** (`service_started`): os dois funcionam sem ele, e os eventos esperam na outbox ou na fila.
- O BFF só espera os microsserviços **iniciarem** (`service_started`). Ele trata a ausência deles com 503 e circuit breaker, e esperar o `healthy` criaria um acoplamento artificial. Um container `healthy` indica que **a própria aplicação** está pronta, não que os serviços que ela chama estejam no ar.

Os dados ficam nos volumes `postgres-data` e `rabbitmq-data` (filas e mensagens pendentes) e sobrevivem a `down` e a reinícios. O script `infrastructure/postgres/init-databases.sh`, que cria os bancos e usuários, **só roda quando o volume é criado**. Para recomeçar do zero (ou depois de mudar o script ou as senhas), apague o volume. **Quem já tinha o volume de antes do `ms-payment` precisa fazer isso uma vez**, senão o banco `ms_payment` não existe e o `ms-payment` não sobe:

```bash
docker compose -f infrastructure/docker-compose.yml down -v
```

| Variável | Padrão | Uso |
|---|---|---|
| `POSTGRES_PORT` | `5432` | Porta publicada do PostgreSQL |
| `POSTGRES_PASSWORD` | `postgres` | Senha do superusuário |
| `BFF_DB_PASSWORD` | `checkout_bff` | Senha do usuário `checkout_bff` |
| `MS_PRODUTOS_DB_PASSWORD` | `ms_produtos` | Senha do usuário `ms_produtos` |
| `MS_PAYMENT_DB_PASSWORD` | `ms_payment` | Senha do usuário `ms_payment` |
| `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` | `checkout` / `checkout` | Usuário do RabbitMQ, usado pelo BFF e pelo `ms-payment` |
| `RABBITMQ_PORT` / `RABBITMQ_MANAGEMENT_PORT` | `5672` / `15672` | Portas publicadas do RabbitMQ (AMQP e painel) |

As senhas padrão servem só para desenvolvimento.

No compose, o BFF fala com os microsserviços pela rede interna, usando o nome do serviço: `MS_PRODUTOS_URL=http://ms-produtos:8081`, `MS_MEIOS_PAGAMENTO_URL=http://ms-meios-pagamento:8082` e `MS_PAYMENT_URL=http://ms-payment:8083`. As portas publicadas são 8080 (BFF), 8081 (ms-produtos), 8082 (ms-meios-pagamento), 8083 (ms-payment) e 5432 (PostgreSQL). Se estiverem em uso, troque com `APP_PORT`, `MS_PRODUTOS_PORT`, `MS_MEIOS_PAGAMENTO_PORT`, `MS_PAYMENT_PORT` e `POSTGRES_PORT`:

```bash
APP_PORT=8090 MS_PRODUTOS_PORT=8091 MS_MEIOS_PAGAMENTO_PORT=8092 MS_PAYMENT_PORT=8093 POSTGRES_PORT=5433 \
  docker compose -f infrastructure/docker-compose.yml up -d --build
```

## Executando os testes

Cada aplicação é testada de forma independente:

```bash
cd bff-checkout && ./mvnw test
cd ms-produtos && ./mvnw test
cd ms-meios-pagamento && ./mvnw test
cd ms-payment && ./mvnw test
```

Os testes do BFF **não** precisam dos microsserviços rodando. Os testes de integração usam versões falsas do `ms-produtos`, do `ms-meios-pagamento` e do `ms-payment` (`HttpServer` do JDK), e os testes dos adapters usam o `MockRestServiceServer`.

Os testes do BFF, do `ms-produtos` e do `ms-payment` **precisam do Docker**: o Testcontainers sobe um PostgreSQL 17 real e descartável (URL `jdbc:tc:` em `src/test/resources/application.properties`). Os testes de mensageria do BFF e do `ms-payment` sobem também um RabbitMQ (`rabbitmq:4.1-management-alpine`). Nenhum banco ou broker local é usado. Na primeira execução, as imagens são baixadas.

Detalhes de API, contrato de erro, regras de negócio e coleções `.http` estão no [README do BFF](bff-checkout/README.md). Os contratos dos microsserviços estão nos READMEs do [ms-produtos](ms-produtos/README.md), do [ms-meios-pagamento](ms-meios-pagamento/README.md) e do [ms-payment](ms-payment/README.md).

## Próximos passos

- PostgreSQL no `ms-meios-pagamento`, implementando `PaymentMethodRepository`.
- Chave de idempotência entre BFF e `ms-payment` (o `cartId`) e reconciliação dos carrinhos em `PROCESSING`, consultando o `ms-payment`.
- Redis como cache do catálogo e Kafka para o evento de pagamento aprovado.
- Rate limit por cliente (IP ou usuário) e distribuído entre réplicas, por exemplo com Bucket4j + Redis.
- Métricas e painéis dos circuit breakers e do rate limit.
