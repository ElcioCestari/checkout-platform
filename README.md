# Checkout Platform

Monorepo da plataforma de checkout de assinaturas. Reúne aplicações Spring Boot **independentes**: cada uma tem seu próprio `pom.xml`, Maven Wrapper, Dockerfile e testes. Não há projeto Maven multimódulo nem classes Java compartilhadas entre elas. A comunicação é só por HTTP.

## Arquitetura

```
                                          GET /products/{slug}   ┌──────────────────────┐
                                       ┌────────────────────────▶│     ms-produtos      │
             ┌──────────────┐          │                         │  :8081 · catálogo    │
 Frontend ──▶│ bff-checkout │──────────┤                         └──────────────────────┘
             │    :8080     │          │  GET /payment-methods   ┌──────────────────────┐
             └──────────────┘          └────────────────────────▶│  ms-meios-pagamento  │
                                                                 │  :8082 · meios       │
                                                                 └──────────────────────┘
 Frontend → BFF: POST /operations/pre-checkout, POST /operations/checkout
 BFF: orquestração, carrinho, meios oferecidos por carrinho,
      validação do meio escolhido, gateway (mock), contrato de erro
```

| Aplicação | Responsabilidade | Arquitetura | Porta |
|---|---|---|---|
| [`bff-checkout`](bff-checkout) | Orquestra o pré-checkout e o checkout para o frontend: monta o carrinho com os produtos do `ms-produtos` e os meios do `ms-meios-pagamento`, registra os meios oferecidos em cada carrinho, valida e cobra o pagamento (simulado) e traduz erros para o contrato do frontend | Hexagonal (ports & adapters) | 8080 |
| [`ms-produtos`](ms-produtos) | Dono dos dados do catálogo de produtos. Expõe a consulta de produto por slug | Camadas (`controller` → `service` → `repository`) | 8081 |
| [`ms-meios-pagamento`](ms-meios-pagamento) | Dono dos meios de pagamento aceitos pela plataforma. Expõe a lista de meios disponíveis | Camadas (`controller` → `service` → `repository`) | 8082 |

O BFF acessa cada microsserviço por uma porta de saída, implementada por um adapter HTTP com DTOs próprios:

| Porta (domínio do BFF) | Adapter HTTP | Microsserviço |
|---|---|---|
| `ProductCatalogPort` | `MsProdutosProductCatalogAdapter` | `ms-produtos` |
| `PaymentMethodsPort` | `MsMeiosPagamentoPaymentMethodsAdapter` | `ms-meios-pagamento` |

O caso de uso de pré-checkout não conhece HTTP nem os dados internos dos microsserviços.

O `ms-meios-pagamento` só informa quais meios a plataforma aceita. Registrar os meios oferecidos em cada carrinho e validar, no checkout, se o meio escolhido foi oferecido naquele carrinho continua sendo regra do BFF. O gateway de pagamento continua simulado dentro do BFF.

## Resiliência

| Mecanismo | Onde | Resumo |
|---|---|---|
| Health checks (Actuator) | As três aplicações | Só `health` é exposto: `/actuator/health`, `/actuator/health/liveness` e `/actuator/health/readiness`, sem detalhes internos |
| Circuit breaker (Resilience4j) | BFF, nas chamadas ao `ms-produtos` e ao `ms-meios-pagamento` | Um circuito por integração, com limites próprios. Aberto, falha na hora com o mesmo 503 de indisponibilidade, sem chamar o serviço. O 404 de produto não abre o circuito |
| Rate limiting (Resilience4j) | BFF, só em `POST /operations/checkout` | `@RateLimiter` com 10 requisições por minuto (configurável), somando todos os clientes. Excedente recebe `429 TOO_MANY_REQUESTS` no contrato de erro, sem executar o checkout |

```bash
curl -s http://localhost:8080/actuator/health/readiness   # BFF
curl -s http://localhost:8081/actuator/health/readiness   # ms-produtos
curl -s http://localhost:8082/actuator/health/readiness   # ms-meios-pagamento
# {"status":"UP"}
```

A liveness e a readiness do BFF **não** dependem dos microsserviços: com eles fora do ar, o BFF continua `UP` e o pré-checkout responde 503. Assim o BFF não é reiniciado nem tirado do tráfego à toa, e o checkout de carrinhos já criados continua funcionando.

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
| Local | Java 21 ou superior. O Maven vem pelo wrapper `./mvnw` de cada aplicação |
| Docker | Docker e Docker Compose. Não precisa de Java na máquina |

Stack: Java 21 · Spring Boot 4.1 (Web MVC, Actuator) · Resilience4j (BFF) · JUnit 5 · Mockito · Docker.

## Executando cada aplicação individualmente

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

**bff-checkout** (porta 8080, procura o `ms-produtos` em `http://localhost:8081` e o `ms-meios-pagamento` em `http://localhost:8082`):

```bash
cd bff-checkout
./mvnw spring-boot:run
```

O BFF sobe mesmo sem os microsserviços, mas aí o pré-checkout devolve `503 PRODUCT_CATALOG_UNAVAILABLE` (sem `ms-produtos`) ou `503 PAYMENT_METHODS_UNAVAILABLE` (sem `ms-meios-pagamento`).

Para trocar portas ou endereços:

```bash
# microsserviços em outras portas
SERVER_PORT=9091 ./mvnw spring-boot:run   # dentro de ms-produtos
SERVER_PORT=9092 ./mvnw spring-boot:run   # dentro de ms-meios-pagamento

# BFF em outra porta, apontando para os microsserviços
MS_PRODUTOS_URL=http://localhost:9091 MS_MEIOS_PAGAMENTO_URL=http://localhost:9092 \
  ./mvnw spring-boot:run -Dspring-boot.run.arguments=--server.port=8090
```

### Pelo IntelliJ

Cada aplicação é um projeto Maven próprio. Se o IntelliJ não mostrar o botão de executar ao lado do `main`, clique com o botão direito no `pom.xml` da aplicação e escolha **Add as Maven Project**. Depois disso, cada `*Application` pode ser executada e depurada individualmente:

| Aplicação | Classe principal |
|---|---|
| `bff-checkout` | `com.elciocestari.checkoutbff.CheckoutBffApplication` |
| `ms-produtos` | `com.elciocestari.msprodutos.MsProdutosApplication` |
| `ms-meios-pagamento` | `com.elciocestari.msmeiospagamento.MsMeiosPagamentoApplication` |

## Executando as três aplicações juntas

### Localmente (três terminais)

```bash
# terminal 1
cd ms-produtos && ./mvnw spring-boot:run

# terminal 2
cd ms-meios-pagamento && ./mvnw spring-boot:run

# terminal 3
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

Cada container tem um healthcheck que chama a readiness do Actuator com `curl` (que já vem na imagem `eclipse-temurin:21-jre`), a cada 10s, com timeout de 3s, 3 tentativas e 40s de tolerância na subida. Acompanhe com `docker compose -f infrastructure/docker-compose.yml ps`. Um container `healthy` indica que **a própria aplicação** está pronta, não que as dependências dela estejam no ar. Por isso o BFF só espera os microsserviços **iniciarem** (`depends_on` sem `service_healthy`): ele trata a ausência deles com 503 e circuit breaker, e esperar o `healthy` criaria um acoplamento artificial.

No compose, o BFF fala com os microsserviços pela rede interna, usando o nome do serviço: `MS_PRODUTOS_URL=http://ms-produtos:8081` e `MS_MEIOS_PAGAMENTO_URL=http://ms-meios-pagamento:8082`. As portas publicadas são 8080 (BFF), 8081 (ms-produtos) e 8082 (ms-meios-pagamento). Se estiverem em uso, troque com `APP_PORT`, `MS_PRODUTOS_PORT` e `MS_MEIOS_PAGAMENTO_PORT`:

```bash
APP_PORT=8090 MS_PRODUTOS_PORT=8091 MS_MEIOS_PAGAMENTO_PORT=8092 \
  docker compose -f infrastructure/docker-compose.yml up -d --build
```

## Executando os testes

Cada aplicação é testada de forma independente:

```bash
cd bff-checkout && ./mvnw test
cd ms-produtos && ./mvnw test
cd ms-meios-pagamento && ./mvnw test
```

Os testes do BFF **não** precisam dos microsserviços rodando. O teste de integração usa versões falsas do `ms-produtos` e do `ms-meios-pagamento` (`HttpServer` do JDK), e os testes dos adapters usam o `MockRestServiceServer`.

Detalhes de API, contrato de erro, regras de negócio e coleções `.http` estão no [README do BFF](bff-checkout/README.md). Os contratos dos microsserviços estão nos READMEs do [ms-produtos](ms-produtos/README.md) e do [ms-meios-pagamento](ms-meios-pagamento/README.md).

## Próximos passos

- PostgreSQL nos microsserviços, implementando `ProductRepository` e `PaymentMethodRepository`.
- Redis como cache do catálogo e Kafka para o evento de pagamento aprovado.
- Rate limit por cliente (IP ou usuário) e distribuído entre réplicas, por exemplo com Bucket4j + Redis.
- Métricas e painéis dos circuit breakers e do rate limit.
