# MesaDigital Server

Servidor Ktor para o sistema MesaDigital Pro.

## Requisitos

- Java 17+
- PostgreSQL 12+

## Configuração

1. **Criar banco de dados:**
```bash
# Executar o schema no PostgreSQL
cd ../database
psql -U postgres -f schema.sql
```

2. **Configurar conexão:**
```bash
# Copiar e editar o arquivo de configuração
copy .env.example .env
# Editar DATABASE_URL, DATABASE_USER, DATABASE_PASSWORD
```

3. **Rodar o servidor:**
```bash
# Windows
gradlew.bat run

# Linux/Mac
./gradlew run
```

## Deploy Gratuito (Docker / Render Free)

1. **Testar Docker localmente:**
```bash
cd server
docker build -t mesadigital-pro-api .
docker run --rm -p 8080:8080 --env-file .env mesadigital-pro-api
```

2. **Publicar no Render Free (£0, sem cartão):**
   - Crie uma conta grátis no Render e conecte o repositório GitHub (`render.yaml` na raiz já configura tudo).
   - Preencha as variáveis secretas no painel: `DATABASE_URL`, `DATABASE_USER`, `DATABASE_PASSWORD`, `JWT_SECRET`, `SUPABASE_URL`, `SUPABASE_SECRET_KEY`.
   - Opcional: crie um monitor grátis no UptimeRobot fazendo ping em `https://<seu-app>.onrender.com/health` a cada 14 min para evitar hibernação.

## Endpoints da API

### Produtos
- `GET /api/produtos` - Lista todos os produtos
- `GET /api/produtos/categoria/{id}` - Produtos por categoria
- `GET /api/categorias` - Lista categorias

### Pedidos
- `POST /api/pedidos` - Criar novo pedido
- `GET /api/pedidos` - Listar pedidos
- `GET /api/pedidos?mesa=5` - Pedidos de uma mesa
- `PATCH /api/pedidos/{id}/status?status=em_preparo` - Atualizar status

### Health
- `GET /health` - Status do servidor

## Exemplo de Pedido

```json
POST /api/pedidos
{
  "mesaNumero": 5,
  "clienteNome": "João",
  "itens": [
    {
      "produtoId": "uuid-do-produto",
      "nomeProduto": "Hambúrguer",
      "quantidade": 2,
      "precoUnitario": 32.90,
      "precoTotal": 65.80
    }
  ],
  "subtotal": 65.80,
  "taxaServico": 6.58,
  "total": 72.38
}
```
