# Checkout Platform

Monorepo da plataforma de checkout de assinaturas. Reúne aplicações Spring Boot **independentes**: cada uma tem seu próprio `pom.xml`, Maven Wrapper, Dockerfile e testes. Não há projeto Maven multimódulo nem classes Java compartilhadas entre elas. A comunicação é só por HTTP.

## Arquitetura

```
             ┌──────────────┐  POST /operations/pre-checkout   ┌──────────────────────┐
 Frontend ──▶│ bff-checkout │  POST /operations/checkout       │                      │
             │   :8080      │── GET /products/{slug} (HTTP) ──▶│     ms-produtos      │
             └──────────────┘                                  │       :8081          │
              orquestração, carrinho,                          │ catálogo em memória  │
              meios de pagamento (mock),                       └──────────────────────┘
              gateway (mock), contrato de erro
```

| Aplicação | Responsabilidade | Arquitetura | Porta |
|---|---|---|---|
| [`bff-checkout`](bff-checkout) | Orquestra o pré-checkout e o checkout para o frontend: monta o carrinho, consulta o catálogo no `ms-produtos`, valida e cobra o pagamento (simulado) e traduz erros para o contrato do frontend | Hexagonal (ports & adapters) | 8080 |
| [`ms-produtos`](ms-produtos) | Dono dos dados do catálogo de produtos. Expõe a consulta de produto por slug | Camadas (`controller` → `service` → `repository`) | 8081 |

O BFF acessa o catálogo por uma porta de saída (`ProductCatalogPort`), implementada por um adapter HTTP (`MsProdutosProductCatalogAdapter`) com DTOs próprios. O caso de uso de pré-checkout não conhece HTTP nem os dados internos do `ms-produtos`.

Meios de pagamento e gateway continuam simulados dentro do BFF. O microsserviço de meios de pagamento fica para uma etapa futura.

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
├── infrastructure/
│   └── docker-compose.yml   # Sobe as duas aplicações juntas
└── README.md
```

## Pré-requisitos

| Forma de execução | Requisito |
|---|---|
| Local | Java 21 ou superior. O Maven vem pelo wrapper `./mvnw` de cada aplicação |
| Docker | Docker e Docker Compose. Não precisa de Java na máquina |

Stack: Java 21 · Spring Boot 4.1 (Web MVC) · JUnit 5 · Mockito · Docker.

## Executando cada aplicação individualmente

**ms-produtos** (porta 8081):

```bash
cd ms-produtos
./mvnw spring-boot:run
curl -s http://localhost:8081/products/premium
```

**bff-checkout** (porta 8080, procura o `ms-produtos` em `http://localhost:8081`):

```bash
cd bff-checkout
./mvnw spring-boot:run
```

O BFF sobe mesmo sem o `ms-produtos`, mas aí o pré-checkout devolve `503 PRODUCT_CATALOG_UNAVAILABLE`.

Para trocar portas ou endereço:

```bash
# ms-produtos em outra porta
SERVER_PORT=9091 ./mvnw spring-boot:run

# BFF em outra porta, apontando para outro ms-produtos
MS_PRODUTOS_URL=http://localhost:9091 ./mvnw spring-boot:run -Dspring-boot.run.arguments=--server.port=8090
```

## Executando as duas aplicações juntas

### Localmente (dois terminais)

```bash
# terminal 1
cd ms-produtos && ./mvnw spring-boot:run

# terminal 2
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

No compose, o BFF fala com o `ms-produtos` pela rede interna (`MS_PRODUTOS_URL=http://ms-produtos:8081`). As portas publicadas são 8080 (BFF) e 8081 (ms-produtos). Se estiverem em uso, troque com `APP_PORT` e `MS_PRODUTOS_PORT`:

```bash
APP_PORT=8090 MS_PRODUTOS_PORT=8091 docker compose -f infrastructure/docker-compose.yml up -d --build
```

## Executando os testes

Cada aplicação é testada de forma independente:

```bash
cd bff-checkout && ./mvnw test
cd ms-produtos && ./mvnw test
```

Os testes do BFF **não** precisam do `ms-produtos` rodando. O teste de integração usa um `ms-produtos` falso (`HttpServer` do JDK) e o teste do adapter usa o `MockRestServiceServer`.

Detalhes de API, contrato de erro, regras de negócio e coleções `.http` estão no [README do BFF](bff-checkout/README.md). O contrato do catálogo está no [README do ms-produtos](ms-produtos/README.md).

## Próximos passos

- `ms-meios-pagamento`, extraindo `PaymentMethodsPort` do BFF.
- PostgreSQL no `ms-produtos`, implementando `ProductRepository`.
- Redis como cache do catálogo e Kafka para o evento de pagamento aprovado.
- Actuator e healthcheck no compose, além de retry e circuit breaker no cliente HTTP do BFF.
