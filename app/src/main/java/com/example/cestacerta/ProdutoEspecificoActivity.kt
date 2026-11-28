package com.example.cestacerta

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class ProdutoEspecificoActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_ID_PRODUTO = "id_produto"
        const val EXTRA_PRODUTO = "produto"
        private const val LIMITE_MERCADOS = 20
        private const val LIMITE_RESULTADOS = 30
    }

    private val formatoReal = NumberFormat.getCurrencyInstance(Locale("pt", "BR"))

    private lateinit var tvProduto: TextView
    private lateinit var listaMercados: LinearLayout
    private lateinit var tvStatusMercados: TextView
    private lateinit var cabecalhoMercados: View

    // Busca em andamento: é cancelada se o usuário pesquisar outro produto
    private var buscaAtual: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_produto_especifico)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.produto_especifico)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        tvProduto = findViewById(R.id.tvProduto)
        listaMercados = findViewById(R.id.listaMercados)
        tvStatusMercados = findViewById(R.id.tvStatusMercados)
        cabecalhoMercados = findViewById(R.id.cabecalhoMercados)

        // Vindo da lista de produtos: já sabemos o id.
        // Vindo de uma busca: só temos o texto digitado.
        val idProduto = intent.getLongExtra(EXTRA_ID_PRODUTO, -1L).takeIf { it > 0 }
        val texto = intent.getStringExtra(EXTRA_PRODUTO) ?: ""
        tvProduto.text = texto
        iniciarBusca(idProduto, texto)

        val campoBusca = findViewById<EditText>(R.id.campoBusca)
        campoBusca.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                val busca = campoBusca.text.toString().trim()
                if (busca.isNotEmpty()) iniciarBusca(null, busca)
                true
            } else {
                false
            }
        }

        configurarBarraInferior()
    }

    private fun iniciarBusca(idProduto: Long?, texto: String) {
        buscaAtual?.cancel()
        buscaAtual = lifecycleScope.launch { carregarProduto(idProduto, texto) }
    }

    private suspend fun carregarProduto(idProduto: Long?, texto: String) {
        listaMercados.removeAllViews()
        cabecalhoMercados.visibility = View.VISIBLE
        mostrarStatus(getString(R.string.carregando))
        try {
            // PASSO 1: descobrir qual produto mostrar
            if (idProduto != null) {
                val produto = buscarProdutos("id", idProduto.toString(), exigirPreco = false, limite = 1)
                    .firstOrNull()
                if (produto == null) {
                    tvProduto.text = texto
                    mostrarStatus(getString(R.string.erro_produto_nao_encontrado))
                } else {
                    mostrarMercados(produto)
                }
                return
            }

            if (texto.isEmpty()) {
                mostrarStatus(getString(R.string.pesquise_produto))
                return
            }

            // Busca por texto: se existir um produto com o nome exato, mostra direto
            val exato = buscarProdutos("nome", texto, exigirPreco = true, limite = 1).firstOrNull()
            if (exato != null) {
                mostrarMercados(exato)
                return
            }

            // Senão, todos os produtos cujo nome contém o texto
            val resultados = buscarProdutos("nome", "%$texto%", exigirPreco = true, limite = LIMITE_RESULTADOS)
            when (resultados.size) {
                0 -> {
                    tvProduto.text = texto
                    mostrarStatus(getString(R.string.nenhum_produto_para, texto))
                }
                1 -> mostrarMercados(resultados[0])
                else -> mostrarResultados(texto, resultados)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mostrarErro(idProduto, texto)
        }
    }

    // Busca na tabela "produtos".
    // coluna "id"   -> SQL: select id, nome, medida from produtos where id = ?
    // coluna "nome" -> SQL: select id, nome, medida from produtos where nome_busca ilike ? order by nome limit ?
    //                 (nome_busca = nome sem acento: "cafe" encontra "Café")
    // exigirPreco = true traz só produtos com preço em algum mercado:
    //   "precos!inner()" é um JOIN com a tabela precos que não traz nenhuma coluna dela,
    //   só descarta os produtos que não têm nenhuma linha lá (e não repete produto).
    private suspend fun buscarProdutos(
        coluna: String,
        valor: String,
        exigirPreco: Boolean,
        limite: Int
    ): List<ProdutoBuscado> {
        val colunas = if (exigirPreco) "id, nome, medida, imagem_url, precos!inner()" else "id, nome, medida, imagem_url"
        return supabase.from("produtos")
            .select(Columns.raw(colunas)) {
                filter {
                    if (coluna == "id") eq("id", valor.toLong()) else ilike("nome_busca", semAcento(valor))
                }
                order("nome", Order.ASCENDING)
                limit(limite.toLong())
            }
            .decodeList<ProdutoBuscado>()
    }

    // Lista de produtos encontrados: tocar em um abre a tela dele
    // (numa tela nova, para o "voltar" retornar a esta lista)
    private fun mostrarResultados(texto: String, resultados: List<ProdutoBuscado>) {
        tvProduto.text = getString(R.string.resultados_para, texto)
        cabecalhoMercados.visibility = View.GONE

        resultados.forEachIndexed { posicao, produto ->
            val cartao = layoutInflater.inflate(R.layout.item_produto, listaMercados, false)
            cartao.findViewById<ImageView>(R.id.ivProduto).mostrarFotoProduto(produto.imagemUrl)
            cartao.findViewById<TextView>(R.id.tvNomeProduto).text = nomeComMedida(produto.nome, produto.medida)
            cartao.findViewById<TextView>(R.id.tvPreco).text = getString(R.string.ver_precos)
            if (posicao == 0) {
                (cartao.layoutParams as ViewGroup.MarginLayoutParams).topMargin = 0
            }
            cartao.setOnClickListener {
                val abrir = Intent(this, ProdutoEspecificoActivity::class.java)
                abrir.putExtra(EXTRA_ID_PRODUTO, produto.id)
                abrir.putExtra(EXTRA_PRODUTO, produto.nome)
                startActivity(abrir)
            }
            listaMercados.addView(cartao)
        }

        if (resultados.size == LIMITE_RESULTADOS) {
            mostrarStatus(getString(R.string.mostrando_primeiros, LIMITE_RESULTADOS))
        } else {
            tvStatusMercados.visibility = View.GONE
        }
    }

    // Mercados que vendem o produto, do mais barato para o mais caro.
    // SQL equivalente:
    //   select empresa_id, empresa_nome, endereco, preco_final, em_promocao
    //   from ranking_produto where produto_id = ? order by preco_final limit 20
    private suspend fun mostrarMercados(produto: ProdutoBuscado) {
        tvProduto.text = nomeComMedida(produto.nome, produto.medida)

        val ranking = supabase.from("ranking_produto")
            .select(Columns.list("empresa_id", "empresa_nome", "endereco", "preco_final", "em_promocao")) {
                filter { eq("produto_id", produto.id) }
                order("preco_final", Order.ASCENDING)
                limit(LIMITE_MERCADOS.toLong())
            }
            .decodeList<RankingProduto>()

        ranking.forEachIndexed { posicao, item ->
            listaMercados.addView(criarCardMercado(item, posicao))
        }
        if (ranking.isEmpty()) {
            mostrarStatus(getString(R.string.produto_sem_precos))
        } else {
            tvStatusMercados.visibility = View.GONE
        }
    }

    private fun criarCardMercado(item: RankingProduto, posicao: Int): View {
        val cartao = layoutInflater.inflate(R.layout.item_mercado_preco, listaMercados, false)
        cartao.findViewById<ImageView>(R.id.ivLogoMercado).setImageResource(R.drawable.ic_pino_mercado)
        cartao.findViewById<TextView>(R.id.tvNomeMercado).text = item.empresaNome
        cartao.findViewById<TextView>(R.id.tvPreco).text = formatoReal.format(item.precoFinal)
        // Selo "PROMOÇÃO" quando o preço deste mercado é promocional
        cartao.findViewById<TextView>(R.id.tvSeloPromocao).visibility =
            if (item.emPromocao) View.VISIBLE else View.GONE

        // O status fica acima da lista; sem ele, o 1º card fica a 12dp do cabeçalho
        if (posicao == 0) {
            (cartao.layoutParams as ViewGroup.MarginLayoutParams).topMargin =
                (12 * resources.displayMetrics.density).toInt()
        }

        cartao.setOnClickListener {
            val abrir = Intent(this, MercadoEspecificoActivity::class.java)
            abrir.putExtra(MercadoEspecificoActivity.EXTRA_ID, item.empresaId)
            abrir.putExtra(MercadoEspecificoActivity.EXTRA_NOME, item.empresaNome)
            abrir.putExtra(MercadoEspecificoActivity.EXTRA_ENDERECO, item.endereco)
            abrir.putExtra(MercadoEspecificoActivity.EXTRA_LOGO, R.drawable.ic_pino_mercado)
            startActivity(abrir)
        }
        return cartao
    }

    // Mostra a medida junto do nome quando ela ainda não faz parte do nome
    private fun nomeComMedida(nome: String, medida: String?): String {
        return if (!medida.isNullOrBlank() && !nome.contains(medida, ignoreCase = true)) "$nome $medida" else nome
    }

    private fun mostrarStatus(texto: String) {
        tvStatusMercados.text = texto
        tvStatusMercados.visibility = View.VISIBLE
        tvStatusMercados.setOnClickListener(null)
    }

    // Mostra a mensagem de erro; ao tocar nela, tenta carregar de novo
    private fun mostrarErro(idProduto: Long?, texto: String) {
        tvStatusMercados.text = getString(R.string.erro_carregar_tentar)
        tvStatusMercados.visibility = View.VISIBLE
        tvStatusMercados.setOnClickListener { iniciarBusca(idProduto, texto) }
    }
}