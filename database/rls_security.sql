-- =====================================================================
-- MesaDigital Pro — Supabase Row Level Security (RLS) Hardening
-- =====================================================================
-- Enables RLS on all 27 application tables with default-deny for public
-- PostgREST roles (anon / authenticated).
--
-- IMPORTANT:
-- Do NOT use FORCE ROW LEVEL SECURITY here. The Ktor server connects
-- directly to PostgreSQL via Session Pooler as the owner/postgres role
-- (which has BYPASSRLS), while all public Supabase REST API requests
-- using anon/authenticated keys are completely blocked.
-- =====================================================================

ALTER TABLE IF EXISTS public.organizacoes ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.lojas ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.usuarios ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.mesas ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.clientes_mesa ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.categorias ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.produtos ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.variacoes ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.opcoes_variacao ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.pedidos ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.itens_pedido ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.fila_cozinha ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.pagamentos ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.reservas ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.gorjetas ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.entregadores ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.rotas_entrega ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.config_fidelidade ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.pontos_cliente ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.resgates_fidelidade ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.feedback_pedido ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.alertas_seguranca ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.auditoria ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.configuracoes_sistema ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.expedientes ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.clientes_delivery ENABLE ROW LEVEL SECURITY;
ALTER TABLE IF EXISTS public.sessoes_refresh ENABLE ROW LEVEL SECURITY;

