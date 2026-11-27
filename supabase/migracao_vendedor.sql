-- =====================================================================
-- CestaCerta — fotos de produto
-- Rodar UMA vez no SQL Editor do Supabase (depois do schema.sql).
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. STORAGE — bucket PÚBLICO de fotos de produto (qualquer um vê).
--    Cada vendedor envia só na própria pasta: produtos/<id do usuário>/<arquivo>.jpg
-- ---------------------------------------------------------------------
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('produtos', 'produtos', true, 2097152, array['image/jpeg'])
on conflict (id) do nothing;

create policy "foto produto: vendedor envia" on storage.objects
  for insert to authenticated
  with check (bucket_id = 'produtos'
              and (storage.foldername(name))[1] = auth.uid()::text
              and exists (select 1 from public.perfis
                          where id = auth.uid() and tipo = 'vendedor'));

-- ---------------------------------------------------------------------
-- 2. PRODUTOS — vendedor pode colocar foto em produto que ainda NÃO tem.
--    O catálogo é compartilhado entre mercados, então ninguém troca a foto
--    (nem o nome) de um produto que outro mercado também usa.
-- ---------------------------------------------------------------------
create policy "produtos: vendedor coloca foto" on produtos
  for update to authenticated
  using (imagem_url is null
         and exists (select 1 from perfis
                     where id = auth.uid() and tipo = 'vendedor'))
  with check (exists (select 1 from perfis
                      where id = auth.uid() and tipo = 'vendedor'));

-- Pelo app, a única coluna de produtos que pode ser alterada é a imagem
revoke update on produtos from anon, authenticated;
grant update (imagem_url) on produtos to authenticated;
