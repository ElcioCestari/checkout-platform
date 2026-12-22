# Checkout Platform

[![CI](https://github.com/ElcioCestari/checkout-platform/actions/workflows/ci.yml/badge.svg)](https://github.com/ElcioCestari/checkout-platform/actions/workflows/ci.yml)

Plataforma de checkout de assinaturas: um BFF e três microsserviços Spring Boot independentes (cada um com seu `pom.xml`, Dockerfile e testes), PostgreSQL e RabbitMQ.

## Arquitetura

```
             ┌──────────────┐  GET /products/{slug}  ┌──────────────────────┐
 Frontend ──▶│ bff-checkout │───────────────────────▶│ ms-produtos   :8081  │
             │    :8080     │  GET /payment-methods  ┌──────────────────────┐
             │              │───────────────────────▶│ ms-meios-pagamento   │
             │              │                        │               :8082  │
             │              │  POST /payments        ┌──────────────────────┐
             │              │───────────────────────▶│ ms-payment    :8083  │
             └──────▲───────┘                        └──────────┬───────────┘
                    │        resultado do pagamento (evento)    │
                    └──────────── RabbitMQ :5672 ◀──────────────┘

 PostgreSQL :5432, um banco por aplicação: checkout_bff · ms_produtos · ms_payment
```

| Aplicação | Responsabilidade |
|---|---|
| [`bff-checkout`](bff-checkout) | Pré-checkout e checkout para o frontend: monta o carrinho, valida o cartão, controla o estado do carrinho (`PENDING → PROCESSING → APPROVED`) e traduz erros para o contrato do frontend |
| [`ms-produtos`](ms-produtos) | Catálogo de produtos |
| [`ms-meios-pagamento`](ms-meios-pagamento) | Meios de pagamento aceitos |
| [`ms-payment`](ms-payment) | Cobrança (gateway simulado: cartão final `0002` é recusado, Pix gera código) e registro das tentativas |

## Como subir (Docker)

Requisito: **Docker** com Docker Compose. Não precisa de Java na máquina.

```bash
docker compose -f infrastructure/docker-compose.yml up -d --build   # sobe tudo
docker compose -f infrastructure/docker-compose.yml ps              # aguarde todos "healthy" (~1 min)
docker compose -f infrastructure/docker-compose.yml logs -f checkout-bff
docker compose -f infrastructure/docker-compose.yml down            # para (mantém os dados)
docker compose -f infrastructure/docker-compose.yml down -v         # para e apaga os dados
```

| Serviço | Endereço |
|---|---|
| BFF | `http://localhost:8080` |
| ms-produtos / ms-meios-pagamento / ms-payment | `http://localhost:8081` / `8082` / `8083` |
| Painel do RabbitMQ | `http://localhost:15672` (usuário e senha `checkout`) |
| PostgreSQL | `localhost:5432` (usuário `postgres`, senha `postgres`) |

> Se você já tinha os volumes de uma versão anterior e algum serviço não sobe, rode `down -v` uma vez: o script que cria os bancos só roda quando o volume é criado.

### Testando

```bash
# 1. pré-checkout: devolve o cartId
curl -s -X POST http://localhost:8080/operations/pre-checkout \
  -H 'Content-Type: application/json' -d '{"products":[{"slug":"premium"}]}'

# 2. checkout com o cartId recebido (aprovado → 200 APROVADO)
curl -s -X POST http://localhost:8080/operations/checkout -H 'Content-Type: application/json' -d '{
  "cartId": "<cartId>",
  "paymentMethod": {"name": "Cartão de Crédito",
    "card": {"holderName": "Ana Souza", "number": "4111111111111111", "expiry": "12/30", "cvv": "123"}}}'
```

- Cartão terminado em **`0002`** → `402 PAYMENT_DECLINED`.
- Pix: `"paymentMethod": {"name": "Pix"}`.
- Cenários prontos (sucesso, recusa e erros) nos arquivos [`bff-checkout/http`](bff-checkout/http), para o HTTP Client do IntelliJ ou o REST Client do VS Code.

### Variáveis úteis

Passe antes do `docker compose ... up -d`:

| Variável | Padrão | Uso |
|---|---|---|
| `APP_PORT`, `MS_PRODUTOS_PORT`, `MS_MEIOS_PAGAMENTO_PORT`, `MS_PAYMENT_PORT` | `8080`–`8083` | Portas publicadas, se estiverem em uso |
| `POSTGRES_PORT`, `RABBITMQ_PORT`, `RABBITMQ_MANAGEMENT_PORT` | `5432`, `5672`, `15672` | Idem para o banco e o broker |
| `PAYMENT_GATEWAY_SIMULATED_DELAY` | `0ms` | Atraso do gateway simulado. Ex.: `8s` reproduz um timeout no checkout |
| `MS_PAYMENT_READ_TIMEOUT` | `5s` | Quanto o BFF espera pelo `ms-payment` |
| `RATE_LIMIT_CHECKOUT_LIMIT` / `RATE_LIMIT_CHECKOUT_WINDOW` | `100` / `1m` | Limite de checkouts por janela |

Exemplo, simulando um timeout: `PAYMENT_GATEWAY_SIMULATED_DELAY=8s docker compose -f infrastructure/docker-compose.yml up -d`. O checkout responde `503 PAYMENT_NOT_CONFIRMED` e, alguns segundos depois, o carrinho é aprovado pelo evento do RabbitMQ, sem nova tentativa do usuário.

## Testes automatizados

Precisam de Java 21 e Docker: o Testcontainers sobe PostgreSQL e RabbitMQ descartáveis. Não dependem do compose.

```bash
cd bff-checkout && ./mvnw test
cd ms-produtos && ./mvnw test
cd ms-meios-pagamento && ./mvnw test
cd ms-payment && ./mvnw test
```

## Principais decisões

- **Um banco por aplicação**: cada uma só acessa o próprio (Spring Data JPA + Flyway). O `ms-meios-pagamento` ainda é em memória.
- **Dados de cartão**: o BFF valida o cartão e envia ao `ms-payment` só os 4 últimos dígitos. Número completo e CVV nunca são gravados nem trafegam entre serviços.
- **Sem cobrança dupla**: cada tentativa tem uma chave de idempotência, enviada ao `ms-payment` no header `Idempotency-Key`. O gateway executa no máximo uma vez por chave.
- **Checkout síncrono + reconciliação por eventos**: o frontend recebe o resultado na resposta. O `ms-payment` também publica o resultado no RabbitMQ (transactional outbox), e o BFF conclui sozinho os carrinhos cuja resposta se perdeu (timeout, queda do BFF). Sem o broker, o checkout continua funcionando.
- **Resiliência no BFF**: circuit breaker por integração, timeouts, rate limit no checkout e health checks que não derrubam o BFF quando um microsserviço cai.

## Documentação detalhada

- [README do BFF](bff-checkout/README.md): API, contrato de erro, regras de negócio, arquitetura hexagonal, resiliência e reconciliação.
- READMEs do [ms-produtos](ms-produtos/README.md), do [ms-meios-pagamento](ms-meios-pagamento/README.md) e do [ms-payment](ms-payment/README.md) (contrato, eventos e outbox).
