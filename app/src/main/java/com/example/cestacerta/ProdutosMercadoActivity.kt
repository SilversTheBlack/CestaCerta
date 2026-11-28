package com.example.cestacerta

import android.app.DatePickerDialog
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import java.text.NumberFormat
import java.time.Duration
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ProdutosMercadoActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_ID_MERCADO = "id_mercado"
        const val EXTRA_NOME = "nome_mercado"
        const val EXTRA_LOGO = "logo_mercado"
        const val EXTRA_CATEGORIA = "categoria"

        private const val LIMITE_PRODUTOS = 50
        private const val ESPERA_BUSCA_MS = 400L
        private const val LIMITE_SUGESTOES = 5
        private const val TAMANHO_FOTO = 512
    }

    private val localBrasil = Locale("pt", "BR")
    private val formatoReal = NumberFormat.getCurrencyInstance(localBrasil)
    private val formatoData = DateTimeFormatter.ofPattern("dd/MM/yyyy", localBrasil)

    private lateinit var listaProdutos: LinearLayout
    private lateinit var tvListaVazia: TextView
    private lateinit var tvAtualizado: TextView
    private lateinit var tvDicaDono: TextView
    private lateinit var campoBusca: EditText

    private var idMercado: Long? = null
    private lateinit var nomeMercado: String
    private lateinit var nomeCategoria: String
    private var logoMercado = 0

    // Descoberto no banco a partir do nome da categoria (null = mostra todas)
    private var idCategoria: Long? = null

    // O usuário logado é o vendedor dono deste mercado? (libera a edição)
    private var souDono = false

    // Busca em andamento: é cancelada quando o usuário digita de novo
    private var buscaAtual: Job? = null

    // Seletor de fotos: o pop-up aberto diz o que fazer com a foto escolhida
    private var aoEscolherFoto: ((Uri) -> Unit)? = null
    private val escolherFoto =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) aoEscolherFoto?.invoke(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_produtos_mercado)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.produtos_mercado)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        idMercado = intent.getLongExtra(EXTRA_ID_MERCADO, -1L).takeIf { it > 0 }
        nomeMercado = intent.getStringExtra(EXTRA_NOME) ?: ""
        logoMercado = intent.getIntExtra(EXTRA_LOGO, R.drawable.ic_pino_mercado)
        nomeCategoria = intent.getStringExtra(EXTRA_CATEGORIA) ?: ""

        listaProdutos = findViewById(R.id.listaProdutos)
        tvListaVazia = findViewById(R.id.tvListaVazia)
        tvAtualizado = findViewById(R.id.tvAtualizado)
        tvDicaDono = findViewById(R.id.tvDicaDono)
        campoBusca = findViewById(R.id.campoBusca)

        findViewById<ImageView>(R.id.ivLogoMercado).setImageResource(logoMercado)
        if (nomeCategoria.isNotEmpty()) campoBusca.hint = getString(R.string.pesquise_em, nomeCategoria)
        tvAtualizado.visibility = View.INVISIBLE

        // Espera o usuário parar de digitar um pouco antes de buscar no banco
        campoBusca.doAfterTextChanged { iniciarBusca(ESPERA_BUSCA_MS) }

        val btnCadastrarProduto = findViewById<MaterialButton>(R.id.btnCadastrarProduto)
        btnCadastrarProduto.setOnClickListener {
            exigirLogin { lifecycleScope.launch { verificarDonoEAbrirCadastro() } }
        }

        iniciarBusca(0)
        // O botão de cadastrar e a dica de edição só aparecem para o dono do mercado
        lifecycleScope.launch {
            supabase.auth.awaitInitialization()
            if (verificarDono() == true) {
                tvDicaDono.visibility = View.VISIBLE
                btnCadastrarProduto.visibility = View.VISIBLE
                mostrarLapis()
            }
        }
        configurarBarraInferior()
    }

    private fun iniciarBusca(espera: Long) {
        buscaAtual?.cancel()
        buscaAtual = lifecycleScope.launch {
            if (espera > 0) delay(espera)
            carregarProdutos()
        }
    }

    // ---------------------------------------------------------------
    // LISTA DE PRODUTOS
    // ---------------------------------------------------------------
    private suspend fun carregarProdutos() {
        val mercado = idMercado
        if (mercado == null) {
            mostrarStatus(getString(R.string.erro_mercado_nao_encontrado))
            return
        }
        mostrarStatus(getString(R.string.carregando_produtos))
        try {
            // PASSO 1 (só na primeira vez): descobrir o id da categoria pelo nome.
            resolverCategoria()

            // PASSO 2: produtos desse mercado (e dessa categoria), filtrados pela busca.
            // SQL equivalente:
            //   select produto_id, nome, medida, imagem_url, preco_final, em_promocao, atualizado_em
            //   from produtos_mercado
            //   where empresa_id = ? and categoria_id = ? and nome ilike '%busca%'
            //   order by nome limit 50
            val busca = campoBusca.text.toString().trim()
            val categoria = idCategoria
            val produtos = supabase.from("produtos_mercado")
                .select(
                    Columns.list(
                        "produto_id", "nome", "medida", "imagem_url",
                        "preco_final", "em_promocao", "atualizado_em"
                    )
                ) {
                    filter {
                        eq("empresa_id", mercado)
                        if (categoria != null) eq("categoria_id", categoria)
                        // nome_busca = nome sem acento: "cafe" encontra "Café"
                        if (busca.isNotEmpty()) ilike("nome_busca", "%${semAcento(busca)}%")
                    }
                    order("nome", Order.ASCENDING)
                    limit(LIMITE_PRODUTOS.toLong())
                }
                .decodeList<ProdutoMercado>()

            // PASSO 3: criar um cartão para cada produto
            listaProdutos.removeAllViews()
            for (produto in produtos) {
                listaProdutos.addView(criarCartaoProduto(produto))
            }
            if (produtos.isEmpty()) {
                mostrarStatus(getString(R.string.nenhum_produto))
                tvAtualizado.visibility = View.INVISIBLE
            } else {
                tvListaVazia.visibility = View.GONE
                mostrarUltimaAtualizacao(produtos)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mostrarErro()
        }
    }

    // Descobre o id da categoria pelo nome que veio da tela anterior (só busca uma vez).
    // Usada pela lista e pelo botão "Cadastrar Produto" (que pode ser tocado antes de a lista carregar).
    // SQL equivalente: select id, nome, icone from categorias where nome ilike ? limit 1
    private suspend fun resolverCategoria(): Long? {
        if (idCategoria == null && nomeCategoria.isNotEmpty()) {
            idCategoria = supabase.from("categorias")
                .select(Columns.list("id", "nome", "icone")) {
                    filter { ilike("nome", nomeCategoria) }
                    limit(1)
                }
                .decodeSingleOrNull<Categoria>()
                ?.id
        }
        return idCategoria
    }

    private fun criarCartaoProduto(produto: ProdutoMercado): View {
        val cartao = layoutInflater.inflate(R.layout.item_produto, listaProdutos, false)
        cartao.findViewById<ImageView>(R.id.ivProduto).mostrarFotoProduto(produto.imagemUrl)
        cartao.findViewById<TextView>(R.id.tvNomeProduto).text = nomeComMedida(produto.nome, produto.medida)
        cartao.findViewById<TextView>(R.id.tvPreco).text = formatoReal.format(produto.precoFinal)
        // Selo "PROMOÇÃO" quando o preço mostrado é o promocional
        cartao.findViewById<TextView>(R.id.tvSeloPromocao).visibility =
            if (produto.emPromocao) View.VISIBLE else View.GONE

        // Lápis de editar: só para o dono (se a verificação terminar depois, mostrarLapis() liga)
        val ivEditar = cartao.findViewById<ImageView>(R.id.ivEditar)
        ivEditar.visibility = if (souDono) View.VISIBLE else View.GONE
        ivEditar.setOnClickListener {
            idMercado?.let { abrirPopupProduto(it, null, produto) }
        }

        cartao.setOnClickListener {
            val abrir = Intent(this, ProdutoEspecificoActivity::class.java)
            abrir.putExtra(ProdutoEspecificoActivity.EXTRA_ID_PRODUTO, produto.produtoId)
            abrir.putExtra(ProdutoEspecificoActivity.EXTRA_PRODUTO, produto.nome)
            startActivity(abrir)
        }
        // Dono do mercado: tocar e segurar abre a edição do preço
        cartao.setOnLongClickListener {
            val mercado = idMercado
            if (!souDono || mercado == null) return@setOnLongClickListener false
            abrirPopupProduto(mercado, null, produto)
            true
        }
        return cartao
    }

    // Liga o lápis nos cartões que já estão na tela (a lista pode ter carregado
    // antes de a verificação de dono terminar)
    private fun mostrarLapis() {
        for (i in 0 until listaProdutos.childCount) {
            listaProdutos.getChildAt(i).findViewById<View>(R.id.ivEditar)?.visibility = View.VISIBLE
        }
    }

    // Mostra a medida junto do nome quando ela ainda não faz parte do nome
    private fun nomeComMedida(nome: String, medida: String?): String =
        if (!medida.isNullOrBlank() && !nome.contains(medida, ignoreCase = true)) "$nome $medida" else nome

    // "Preço atualizado há ..." usando o preço mais recente da lista
    private fun mostrarUltimaAtualizacao(produtos: List<ProdutoMercado>) {
        val maisRecente = produtos.mapNotNull {
            try { OffsetDateTime.parse(it.atualizadoEm) } catch (e: Exception) { null }
        }.maxOrNull()

        if (maisRecente == null) {
            tvAtualizado.visibility = View.INVISIBLE
            return
        }
        val passou = Duration.between(maisRecente, OffsetDateTime.now())
        tvAtualizado.text = when {
            passou.toMinutes() < 1 -> getString(R.string.preco_atualizado_agora)
            passou.toMinutes() < 60 -> getString(R.string.preco_atualizado_minutos, passou.toMinutes())
            passou.toHours() < 24 -> resources.getQuantityString(
                R.plurals.preco_atualizado_horas, passou.toHours().toInt(), passou.toHours()
            )
            else -> resources.getQuantityString(
                R.plurals.preco_atualizado_dias, passou.toDays().toInt(), passou.toDays()
            )
        }
        tvAtualizado.visibility = View.VISIBLE
    }

    private fun mostrarStatus(texto: String) {
        tvListaVazia.text = texto
        tvListaVazia.visibility = View.VISIBLE
        tvListaVazia.setOnClickListener(null)
    }

    // Mostra a mensagem de erro; ao tocar nela, tenta carregar de novo
    private fun mostrarErro() {
        tvListaVazia.text = getString(R.string.erro_carregar_tentar)
        tvListaVazia.visibility = View.VISIBLE
        tvListaVazia.setOnClickListener { iniciarBusca(0) }
    }

    // ---------------------------------------------------------------
    // DONO DO MERCADO
    // ---------------------------------------------------------------

    // Pelas regras do banco, só o vendedor dono do mercado mexe nos preços dele.
    // Devolve null se não deu para conferir (sem conexão).
    private suspend fun verificarDono(): Boolean? {
        val mercado = idMercado ?: return false
        val usuarioId = supabase.auth.currentUserOrNull()?.id ?: return false
        return try {
            // SQL equivalente: select vendedor_id from empresas where id = ?
            val dono = supabase.from("empresas")
                .select(Columns.list("vendedor_id")) {
                    filter { eq("id", mercado) }
                    limit(1)
                }
                .decodeSingleOrNull<DonoEmpresa>()
            souDono = dono?.vendedorId == usuarioId
            souDono
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun verificarDonoEAbrirCadastro() {
        val mercado = idMercado
        // Se a lista ainda não terminou de carregar, o id da categoria pode não existir ainda
        val categoria = try {
            resolverCategoria()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.erro_verificar_mercado), Toast.LENGTH_SHORT).show()
            return
        }
        if (mercado == null || categoria == null) {
            Toast.makeText(this, getString(R.string.abra_categoria_para_cadastrar), Toast.LENGTH_SHORT).show()
            return
        }
        when (verificarDono()) {
            true -> {
                tvDicaDono.visibility = View.VISIBLE
                abrirPopupProduto(mercado, categoria, null)
            }
            false -> Toast.makeText(this, getString(R.string.erro_so_dono), Toast.LENGTH_LONG).show()
            null -> Toast.makeText(this, getString(R.string.erro_verificar_mercado), Toast.LENGTH_SHORT).show()
        }
    }

    // ---------------------------------------------------------------
    // POP-UP DE PRODUTO (cadastro e edição)
    //   existente == null -> cadastrar produto novo nesta categoria
    //   existente != null -> editar preço/promoção/foto ou remover do mercado
    // ---------------------------------------------------------------
    private fun abrirPopupProduto(mercado: Long, categoria: Long?, existente: ProdutoMercado?) {
        val view = layoutInflater.inflate(R.layout.dialog_cadastro_produto, null)
        val dialog = AlertDialog.Builder(this).setView(view).create()

        view.findViewById<ImageView>(R.id.ivLogoMercado).setImageResource(logoMercado)
        view.findViewById<TextView>(R.id.tvNomeMercado).text =
            if (nomeCategoria.isNotEmpty()) "$nomeMercado · $nomeCategoria" else nomeMercado
        view.findViewById<TextView>(R.id.tvTituloDialog).setText(
            if (existente == null) R.string.titulo_cadastrar_produto else R.string.titulo_editar_produto
        )
        view.findViewById<MaterialButton>(R.id.btnCancelar).setOnClickListener { dialog.dismiss() }

        val etNome = view.findViewById<EditText>(R.id.etNomeProduto)
        val tvTituloSugestoes = view.findViewById<TextView>(R.id.tvTituloSugestoes)
        val listaSugestoes = view.findViewById<LinearLayout>(R.id.listaSugestoes)
        val tvProdutoEscolhido = view.findViewById<TextView>(R.id.tvProdutoEscolhido)
        val etPreco = view.findViewById<EditText>(R.id.etPreco)
        val etPromocional = view.findViewById<EditText>(R.id.etPrecoPromocional)
        val tvPromocaoAte = view.findViewById<TextView>(R.id.tvPromocaoAte)
        val ivFoto = view.findViewById<ImageView>(R.id.ivFotoProduto)
        val btnImagem = view.findViewById<TextView>(R.id.btnInserirImagem)
        val btnSalvar = view.findViewById<MaterialButton>(R.id.btnSalvar)
        val btnRemover = view.findViewById<MaterialButton>(R.id.btnRemover)

        // Estado do pop-up
        var produtoEscolhido: ProdutoBuscado? = null   // produto do catálogo que será reaproveitado
        var fotoNova: Uri? = null                      // foto escolhida agora (ainda não enviada)
        var promocaoAte: LocalDate? = null             // null = promoção sem prazo

        // Foto: só dá para escolher se o produto ainda não tem uma
        fun mostrarFotoAtual(url: String?) {
            if (url != null) {
                ivFoto.visibility = View.VISIBLE
                ivFoto.mostrarFotoProduto(url)
                btnImagem.visibility = View.GONE
            } else {
                ivFoto.visibility = if (fotoNova != null) View.VISIBLE else View.GONE
                btnImagem.visibility = View.VISIBLE
            }
        }
        btnImagem.setOnClickListener {
            aoEscolherFoto = { uri ->
                fotoNova = uri
                ivFoto.setImageURI(uri)
                ivFoto.visibility = View.VISIBLE
                btnImagem.setText(R.string.trocar_imagem)
            }
            escolherFoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }

        // A data da promoção só faz sentido com preço promocional: sem ele, o campo fica
        // apagado e a data escolhida é descartada
        fun atualizarCampoData() {
            val temPromocao = etPromocional.text.toString().isNotBlank()
            tvPromocaoAte.isEnabled = temPromocao
            tvPromocaoAte.alpha = if (temPromocao) 1f else 0.5f
            tvPromocaoAte.setHint(if (temPromocao) R.string.sem_prazo else R.string.sem_prazo_desativado)
            if (!temPromocao) {
                promocaoAte = null
                tvPromocaoAte.text = ""
            }
        }
        etPromocional.doAfterTextChanged { atualizarCampoData() }
        atualizarCampoData()

        // Data da promoção: calendário a partir de hoje, com opção "Sem prazo"
        tvPromocaoAte.setOnClickListener {
            val inicial = promocaoAte ?: LocalDate.now()
            val calendario = DatePickerDialog(
                this,
                { _, ano, mes, dia ->
                    promocaoAte = LocalDate.of(ano, mes + 1, dia)
                    tvPromocaoAte.text = promocaoAte?.format(formatoData)
                },
                inicial.year, inicial.monthValue - 1, inicial.dayOfMonth
            )
            calendario.datePicker.minDate =
                LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            calendario.setButton(DialogInterface.BUTTON_NEUTRAL, getString(R.string.botao_sem_prazo)) { _, _ ->
                promocaoAte = null
                tvPromocaoAte.text = ""
            }
            calendario.show()
        }

        if (existente == null) {
            // ---------- CADASTRO: sugere produtos que já existem no catálogo ----------
            mostrarFotoAtual(null)
            var buscaSugestoes: Job? = null
            var preenchendo = false
            etNome.doAfterTextChanged { texto ->
                if (preenchendo) return@doAfterTextChanged
                // Mudou o nome depois de escolher: volta a ser produto novo
                if (produtoEscolhido != null) {
                    produtoEscolhido = null
                    tvProdutoEscolhido.visibility = View.GONE
                    mostrarFotoAtual(null)
                }
                buscaSugestoes?.cancel()
                val busca = texto.toString().trim()
                if (busca.length < 2 || categoria == null) {
                    listaSugestoes.removeAllViews()
                    tvTituloSugestoes.visibility = View.GONE
                    return@doAfterTextChanged
                }
                buscaSugestoes = lifecycleScope.launch {
                    delay(ESPERA_BUSCA_MS)
                    val sugestoes = buscarSugestoes(categoria, busca)
                    listaSugestoes.removeAllViews()
                    tvTituloSugestoes.visibility = if (sugestoes.isEmpty()) View.GONE else View.VISIBLE
                    for (sugestao in sugestoes) {
                        val linha = criarLinhaSugestao(sugestao, listaSugestoes)
                        linha.setOnClickListener {
                            produtoEscolhido = sugestao
                            preenchendo = true
                            etNome.setText(sugestao.nome)
                            etNome.setSelection(sugestao.nome.length)
                            preenchendo = false
                            listaSugestoes.removeAllViews()
                            tvTituloSugestoes.visibility = View.GONE
                            tvProdutoEscolhido.visibility = View.VISIBLE
                            mostrarFotoAtual(sugestao.imagemUrl)
                            etPreco.requestFocus()
                        }
                        listaSugestoes.addView(linha)
                    }
                }
            }
        } else {
            // ---------- EDIÇÃO: carrega o preço que está no banco ----------
            etNome.setText(nomeComMedida(existente.nome, existente.medida))
            etNome.isEnabled = false
            mostrarFotoAtual(existente.imagemUrl)
            btnRemover.visibility = View.VISIBLE
            btnSalvar.isEnabled = false
            lifecycleScope.launch {
                try {
                    // SQL: select preco, preco_promocional, promocao_ate from precos
                    //      where produto_id = ? and empresa_id = ?
                    val atual = supabase.from("precos")
                        .select(Columns.list("preco", "preco_promocional", "promocao_ate")) {
                            filter {
                                eq("produto_id", existente.produtoId)
                                eq("empresa_id", mercado)
                            }
                        }
                        .decodeSingle<PrecoCadastrado>()
                    etPreco.setText(formatarNumero(atual.preco))
                    atual.precoPromocional?.let { etPromocional.setText(formatarNumero(it)) }
                    promocaoAte = atual.promocaoAte?.let { LocalDate.parse(it) }
                    tvPromocaoAte.text = promocaoAte?.format(formatoData) ?: ""
                    btnSalvar.isEnabled = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Toast.makeText(this@ProdutosMercadoActivity, getString(R.string.erro_carregar_preco), Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                }
            }

            btnRemover.setOnClickListener {
                AlertDialog.Builder(this)
                    .setMessage(getString(R.string.confirmar_remover, existente.nome))
                    .setNegativeButton(R.string.cancelar, null)
                    .setPositiveButton(R.string.remover) { _, _ ->
                        lifecycleScope.launch {
                            try {
                                removerDoMercado(existente.produtoId, mercado)
                                Toast.makeText(this@ProdutosMercadoActivity, getString(R.string.produto_removido), Toast.LENGTH_SHORT).show()
                                dialog.dismiss()
                                iniciarBusca(0)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Toast.makeText(this@ProdutosMercadoActivity, getString(R.string.erro_remover), Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    .show()
            }
        }

        btnSalvar.setOnClickListener {
            val nome = etNome.text.toString().trim()
            val preco = converterPreco(etPreco.text.toString())
            val textoPromocional = etPromocional.text.toString().trim()
            val promocional = if (textoPromocional.isEmpty()) null else converterPreco(textoPromocional)

            if (existente == null && nome.isEmpty()) {
                etNome.error = getString(R.string.erro_informe_nome_produto)
                etNome.requestFocus()
                return@setOnClickListener
            }
            if (preco == null || preco <= 0) {
                etPreco.error = getString(R.string.erro_preco_invalido)
                etPreco.requestFocus()
                return@setOnClickListener
            }
            if (textoPromocional.isNotEmpty() && (promocional == null || promocional <= 0)) {
                etPromocional.error = getString(R.string.erro_preco_invalido)
                etPromocional.requestFocus()
                return@setOnClickListener
            }
            if (promocional != null && promocional >= preco) {
                etPromocional.error = getString(R.string.erro_promocao_maior)
                etPromocional.requestFocus()
                return@setOnClickListener
            }
            // Sem preço promocional não existe prazo de promoção
            val ate = if (promocional == null) null else promocaoAte?.toString()

            btnSalvar.isEnabled = false
            lifecycleScope.launch {
                try {
                    val foto = fotoNova?.let { uri ->
                        withContext(Dispatchers.IO) { prepararFoto(uri, TAMANHO_FOTO) }
                    }
                    if (existente == null) {
                        salvarProdutoNovo(mercado, categoria!!, nome, produtoEscolhido, preco, promocional, ate, foto)
                        Toast.makeText(this@ProdutosMercadoActivity, getString(R.string.produto_cadastrado), Toast.LENGTH_SHORT).show()
                    } else {
                        salvarEdicao(mercado, existente, preco, promocional, ate, foto)
                        Toast.makeText(this@ProdutosMercadoActivity, getString(R.string.preco_atualizado_ok), Toast.LENGTH_SHORT).show()
                    }
                    dialog.dismiss()
                    iniciarBusca(0)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: PostgrestRestException) {
                    btnSalvar.isEnabled = true
                    val mensagem = if (e.code == "23505") {
                        getString(R.string.erro_produto_ja_no_mercado)
                    } else {
                        getString(R.string.erro_salvar)
                    }
                    Toast.makeText(this@ProdutosMercadoActivity, mensagem, Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    btnSalvar.isEnabled = true
                    Toast.makeText(this@ProdutosMercadoActivity, getString(R.string.erro_salvar), Toast.LENGTH_SHORT).show()
                }
            }
        }

        dialog.setOnDismissListener { aoEscolherFoto = null }
        dialog.show()
    }

    private fun criarLinhaSugestao(produto: ProdutoBuscado, pai: LinearLayout): View {
        val linha = layoutInflater.inflate(R.layout.item_produto, pai, false)
        linha.layoutParams.height = (48 * resources.displayMetrics.density).toInt()
        (linha.layoutParams as LinearLayout.LayoutParams).topMargin = (6 * resources.displayMetrics.density).toInt()
        linha.findViewById<ImageView>(R.id.ivProduto).mostrarFotoProduto(produto.imagemUrl)
        linha.findViewById<TextView>(R.id.tvNomeProduto).apply {
            text = nomeComMedida(produto.nome, produto.medida)
            textSize = 13f
        }
        linha.findViewById<TextView>(R.id.tvPreco).text = ""
        return linha
    }

    // Produtos do catálogo, nesta categoria, com nome parecido com o digitado.
    // SQL: select id, nome, medida, imagem_url from produtos
    //      where categoria_id = ? and nome ilike '%texto%' order by nome limit 5
    private suspend fun buscarSugestoes(categoria: Long, texto: String): List<ProdutoBuscado> =
        try {
            supabase.from("produtos")
                .select(Columns.list("id", "nome", "medida", "imagem_url")) {
                    filter {
                        eq("categoria_id", categoria)
                        ilike("nome_busca", "%${semAcento(texto)}%")
                    }
                    order("nome", Order.ASCENDING)
                    limit(LIMITE_SUGESTOES.toLong())
                }
                .decodeList<ProdutoBuscado>()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }

    private suspend fun salvarProdutoNovo(
        mercado: Long,
        categoria: Long,
        nome: String,
        escolhido: ProdutoBuscado?,
        preco: Double,
        promocional: Double?,
        ate: String?,
        foto: ByteArray?
    ) {
        val usuarioId = supabase.auth.currentUserOrNull()?.id ?: error("sem login")

        // PASSO 1: reaproveitar um produto do catálogo, se existir.
        // Mesmo sem escolher na lista, procura um com o mesmo nome (ignorando maiúsculas).
        // SQL: select id, nome, medida, imagem_url from produtos
        //      where categoria_id = ? and nome ilike ? limit 1
        val existente = escolhido ?: supabase.from("produtos")
            .select(Columns.list("id", "nome", "medida", "imagem_url")) {
                filter {
                    eq("categoria_id", categoria)
                    // Sem acento: "Cafe Pilao" é considerado o mesmo produto que "Café Pilão"
                    ilike("nome_busca", semAcento(nome))
                }
                limit(1)
            }
            .decodeSingleOrNull<ProdutoBuscado>()

        val idProduto = if (existente != null) {
            // Produto já existe: só coloca a foto se ele ainda não tiver
            if (foto != null && existente.imagemUrl == null) colocarFoto(existente.id, usuarioId, foto)
            existente.id
        } else {
            // PASSO 1b: produto novo no catálogo (com a foto, se tiver).
            // SQL: insert into produtos (categoria_id, nome, imagem_url) values (?, ?, ?) returning id
            val url = foto?.let { enviarFotoProduto(usuarioId, it) }
            supabase.from("produtos")
                .insert(NovoProduto(categoria, nome, url)) { select(Columns.list("id")) }
                .decodeSingle<ProdutoCriado>()
                .id
        }

        // PASSO 2: grava o preço desse produto neste mercado.
        // SQL: insert into precos (produto_id, empresa_id, preco, preco_promocional, promocao_ate)
        //      values (?, ?, ?, ?, ?)
        supabase.from("precos").insert(NovoPreco(idProduto, mercado, preco, promocional, ate))
    }

    private suspend fun salvarEdicao(
        mercado: Long,
        produto: ProdutoMercado,
        preco: Double,
        promocional: Double?,
        ate: String?,
        foto: ByteArray?
    ) {
        // SQL: update precos set preco = ?, preco_promocional = ?, promocao_ate = ?
        //      where produto_id = ? and empresa_id = ?
        supabase.from("precos").update(AtualizarPreco(preco, promocional, ate)) {
            filter {
                eq("produto_id", produto.produtoId)
                eq("empresa_id", mercado)
            }
        }
        if (foto != null && produto.imagemUrl == null) {
            val usuarioId = supabase.auth.currentUserOrNull()?.id ?: return
            colocarFoto(produto.produtoId, usuarioId, foto)
        }
    }

    // Envia a foto e grava no produto (o banco só deixa se ele ainda não tiver foto)
    // SQL: update produtos set imagem_url = ? where id = ? and imagem_url is null
    private suspend fun colocarFoto(idProduto: Long, usuarioId: String, foto: ByteArray) {
        val url = enviarFotoProduto(usuarioId, foto)
        supabase.from("produtos").update(AtualizarFoto(url)) {
            filter {
                eq("id", idProduto)
                exact("imagem_url", null)
            }
        }
    }

    // SQL: delete from precos where produto_id = ? and empresa_id = ?
    private suspend fun removerDoMercado(idProduto: Long, mercado: Long) {
        supabase.from("precos").delete {
            filter {
                eq("produto_id", idProduto)
                eq("empresa_id", mercado)
            }
        }
    }

    private fun formatarNumero(valor: Double): String = String.format(localBrasil, "%.2f", valor)

    private fun converterPreco(texto: String): Double? {
        return texto.replace("R$", "")
            .replace(" ", "")
            .replace(",", ".")
            .toDoubleOrNull()
    }
}
