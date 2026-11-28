-- =====================================================================
-- CestaCerta — foto do produto na tela de Notificações
-- Rodar UMA vez no SQL Editor do Supabase (depois de migracao_notificacoes.sql).
-- Só acrescenta a coluna imagem_url no FINAL da view promocoes_ativas.
-- =====================================================================

create or replace view promocoes_ativas with (security_invoker = true) as
select
  e.id                as empresa_id,
  e.nome              as empresa_nome,
  p.id                as produto_id,
  p.nome              as produto_nome,
  pr.preco,
  pr.preco_promocional,
  round((1 - pr.preco_promocional / pr.preco) * 100)::int as desconto,
  pr.promocao_ate,
  pr.atualizado_em,
  p.imagem_url
from precos pr
join empresas e on e.id = pr.empresa_id
join produtos p on p.id = pr.produto_id
where pr.preco_promocional is not null
  and pr.preco_promocional < pr.preco
  and (pr.promocao_ate is null or pr.promocao_ate >= current_date);

notify pgrst, 'reload schema';
