-- =====================================================================
-- CestaCerta — busca sem diferenciar acentos ("cafe" encontra "Café")
-- Rodar UMA vez no SQL Editor do Supabase (depois das outras migrações).
-- =====================================================================

-- Extensão do Postgres que tira acentos: unaccent('Café') = 'Cafe'
create extension if not exists unaccent with schema extensions;

-- Nome "normalizado" para busca: sem acento e em minúsculas.
-- Precisa ser "immutable" para poder ser usado numa coluna calculada.
create or replace function public.sem_acento(texto text) returns text
language sql immutable parallel safe strict
set search_path = public, extensions
as $$ select lower(unaccent('unaccent', texto)) $$;

-- Coluna calculada automaticamente pelo banco (o app nunca grava nela).
-- O app busca com: nome_busca ilike '%<texto sem acento>%'
alter table produtos   add column if not exists nome_busca text
  generated always as (public.sem_acento(nome)) stored;
alter table empresas   add column if not exists nome_busca text
  generated always as (public.sem_acento(nome)) stored;
alter table categorias add column if not exists nome_busca text
  generated always as (public.sem_acento(nome)) stored;

-- Índice para a busca de produtos por pedaço do nome continuar rápida
create index if not exists produtos_nome_busca_trgm_idx
  on produtos using gin (nome_busca gin_trgm_ops);

-- A view da tela de Produtos do Mercado ganha a coluna nova (sempre no FINAL,
-- porque "create or replace view" não deixa mudar a ordem das colunas que já existem)
create or replace view produtos_mercado with (security_invoker = true) as
select
  pa.empresa_id,
  p.categoria_id,
  p.id          as produto_id,
  p.nome,
  p.marca,
  p.medida,
  p.imagem_url,
  pa.preco_final,
  pa.em_promocao,
  pa.atualizado_em,
  p.nome_busca
from precos_atuais pa
join produtos p on p.id = pa.produto_id;

-- Avisa a API do Supabase das colunas novas
notify pgrst, 'reload schema';
