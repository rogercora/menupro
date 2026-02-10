-- Migração: Adicionar campos de pagamento na tabela pedidos
-- Data: 2026-02-10
-- Descrição: Adiciona status_pagamento, forma_pagamento e pago_em para suportar módulo Caixa

-- 1. Criar ENUM status_pagamento se não existir
DO $$ 
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname = 'status_pagamento') THEN
        CREATE TYPE status_pagamento AS ENUM ('pendente', 'pago', 'cancelado');
    END IF;
END $$;

-- 2. Adicionar colunas de pagamento na tabela pedidos
ALTER TABLE pedidos 
    ADD COLUMN IF NOT EXISTS status_pagamento status_pagamento DEFAULT 'pendente',
    ADD COLUMN IF NOT EXISTS forma_pagamento VARCHAR(30),
    ADD COLUMN IF NOT EXISTS pago_em TIMESTAMP;

-- 3. Atualizar pedidos existentes para ter status_pagamento = 'pendente'
UPDATE pedidos 
SET status_pagamento = 'pendente' 
WHERE status_pagamento IS NULL;

-- 4. Criar índice para melhorar performance de consultas do Caixa
CREATE INDEX IF NOT EXISTS idx_pedidos_status_pagamento ON pedidos(status_pagamento);
CREATE INDEX IF NOT EXISTS idx_pedidos_status_entregue_pagamento ON pedidos(status, status_pagamento) 
WHERE status = 'entregue';
