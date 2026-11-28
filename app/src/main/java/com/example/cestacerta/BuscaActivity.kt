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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

// Resultados da busca: categorias, mercados e produtos cujo nome contém o texto.
class BuscaActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_TEXTO = "texto_busca"
        private const val LIMITE_MERCADOS = 10
        private const val LIMITE_PRODUTOS = 20
    }

    private lateinit var campoBusca: EditText
    private lateinit var tvStatusBusca: TextView
    private lateinit var tvTituloCategorias: TextView
    private lateinit var tvTituloMercados: TextView
    private lateinit var tvTituloProdutos: TextView
    private lateinit var listaCategorias: LinearLayout
    private lateinit var listaMercados: LinearLayout
    private lateinit var listaProdutos: LinearLayout

    // Busca em andamento: é cancelada se o usuário pesquisar outra coisa
    private var buscaAtual: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_busca)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.busca)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        campoBusca = findViewById(R.id.campoBusca)
        tvStatusBusca = findViewById(R.id.tvStatusBusca)
        tvTituloCategorias = findViewById(R.id.tvTituloCategorias)
        tvTituloMercados = findViewById(R.id.tvTituloMercados)
        tvTituloProdutos = findViewById(R.id.tvTituloProdutos)
        listaCategorias = findViewById(R.id.listaCategorias)
        listaMercados = findViewById(R.id.listaMercados)
        listaProdutos = findViewById(R.id.listaProdutos)

        val texto = intent.getStringExtra(EXTRA_TEXTO) ?: ""
        campoBusca.setText(texto)

        campoBusca.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                val busca = campoBusca.text.toString().trim()
                if (busca.isNotEmpty()) iniciarBusca(busca, abrirSeUnico = false)
                true
            } else {
                false
            }
        }

        iniciarBusca(texto, abrirSeUnico = true)
        configurarBarraInferior()
    }

    private fun iniciarBusca(texto: String, abrirSeUnico: Boolean) {
        buscaAtual?.cancel()
        buscaAtual = lifecycleScope.launch { buscar(texto, abrirSeUnico) }
    }

  //busca funcionando
    private suspend fun buscar(texto: String, abrirSeUnico: Boolean) {
        limparResultados()
        if (texto.isEmpty()) {
            mostrarStatus(getString(R.string.busca_vazia))
            return
        }
        mostrarStatus(getString(R.string.buscando))
        try {
            // Busca na coluna nome_busca (nome sem acento, em minúsculas): "cafe" encontra "Café"
            val padrao = "%${semAcento(texto)}%"

            // As três buscas rodam ao mesmo tempo (async) e esperamos todas (await)
            val (categorias, mercados, produtos) = coroutineScope {
                // SQL: select id, nome, icone from categorias where nome_busca ilike '%texto%' order by nome
                val categorias = async {
                    supabase.from("categorias")
                        .select(Columns.list("id", "nome", "icone")) {
                            filter { ilike("nome_busca", padrao) }
                            order("nome", Order.ASCENDING)
                        }
                        .decodeList<Categoria>()
                }
                // SQL: select id, nome, endereco from empresas where nome_busca ilike '%texto%' order by nome limit 10
                val mercados = async {
                    supabase.from("empresas")
                        .select(Columns.list("id", "nome", "endereco")) {
                            filter { ilike("nome_busca", padrao) }
                            order("nome", Order.ASCENDING)
                            limit(LIMITE_MERCADOS.toLong())
                        }
                        .decodeList<Mercado>()
                }
                // Só produtos com preço em algum mercado ("precos!inner()": JOIN sem trazer colunas)
                // SQL: select id, nome, medida, imagem_url from produtos where nome_busca ilike '%texto%'
                //      and exists (preço) order by nome limit 20
                val produtos = async {
                    supabase.from("produtos")
                        .select(Columns.raw("id, nome, medida, imagem_url, precos!inner()")) {
                            filter { ilike("nome_busca", padrao) }
                            order("nome", Order.ASCENDING)
                            limit(LIMITE_PRODUTOS.toLong())
                        }
                        .decodeList<ProdutoBuscado>()
                }
                Triple(categorias.await(), mercados.await(), produtos.await())
            }

            val total = categorias.size + mercados.size + produtos.size
            if (total == 0) {
                mostrarStatus(getString(R.string.busca_nada_encontrado, texto))
                return
            }
            if (abrirSeUnico && total == 1) {
                when {
                    categorias.isNotEmpty() -> abrirCategoria(categorias[0])
                    mercados.isNotEmpty() -> abrirMercado(mercados[0])
                    else -> abrirProduto(produtos[0])
                }
                finish()
                return
            }

            tvStatusBusca.visibility = View.GONE
            mostrarSecao(tvTituloCategorias, listaCategorias, categorias) { criarCardCategoria(it) }
            mostrarSecao(tvTituloMercados, listaMercados, mercados) { criarCardMercado(it) }
            mostrarSecao(tvTituloProdutos, listaProdutos, produtos) { criarCardProduto(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mostrarErro(texto)
        }
    }

    // Mostra o título e os cards de uma seção (ou esconde a seção, se estiver vazia)
    private fun <T> mostrarSecao(
        titulo: TextView,
        lista: LinearLayout,
        itens: List<T>,
        criarCard: (T) -> View
    ) {
        titulo.visibility = if (itens.isEmpty()) View.GONE else View.VISIBLE
        for (item in itens) lista.addView(criarCard(item))
    }

    // ---------------------------------------------------------------
    // Cards (reaproveitam os moldes das outras telas)
    // ---------------------------------------------------------------
    private fun criarCardCategoria(categoria: Categoria): View {
        val card = layoutInflater.inflate(R.layout.item_categoria_inicio, listaCategorias, false)
        card.findViewById<TextView>(R.id.tvNomeCategoria).text = categoria.nome
        card.findViewById<ImageView>(R.id.ivIconeCategoria).setImageResource(iconeDaCategoria(categoria.nome))
        card.setOnClickListener { abrirCategoria(categoria) }
        return card
    }

    private fun criarCardMercado(mercado: Mercado): View {
        val card = layoutInflater.inflate(R.layout.item_mercado_inicio, listaMercados, false)
        card.findViewById<TextView>(R.id.tvNomeMercado).text = mercado.nome
        card.findViewById<TextView>(R.id.tvEnderecoMercado).text = mercado.endereco
        card.setOnClickListener { abrirMercado(mercado) }
        return card
    }

    private fun criarCardProduto(produto: ProdutoBuscado): View {
        val card = layoutInflater.inflate(R.layout.item_produto, listaProdutos, false)
        card.findViewById<ImageView>(R.id.ivProduto).mostrarFotoProduto(produto.imagemUrl)
        val medida = produto.medida
        card.findViewById<TextView>(R.id.tvNomeProduto).text =
            if (!medida.isNullOrBlank() && !produto.nome.contains(medida, ignoreCase = true)) {
                "${produto.nome} $medida"
            } else {
                produto.nome
            }
        card.findViewById<TextView>(R.id.tvPreco).text = getString(R.string.ver_precos)
        // O molde de produto tem 22dp em cima; aqui os cards ficam mais juntos, como nas outras seções
        (card.layoutParams as ViewGroup.MarginLayoutParams).topMargin =
            (10 * resources.displayMetrics.density).toInt()
        card.setOnClickListener { abrirProduto(produto) }
        return card
    }

    // ---------------------------------------------------------------
    // Abrir as telas de cada tipo de resultado
    // ---------------------------------------------------------------
    private fun abrirCategoria(categoria: Categoria) {
        startActivity(
            Intent(this, CategoriaActivity::class.java)
                .putExtra(CategoriaActivity.EXTRA_CATEGORIA, categoria.nome)
        )
    }

    private fun abrirMercado(mercado: Mercado) {
        startActivity(
            Intent(this, MercadoEspecificoActivity::class.java)
                .putExtra(MercadoEspecificoActivity.EXTRA_ID, mercado.id)
                .putExtra(MercadoEspecificoActivity.EXTRA_NOME, mercado.nome)
                .putExtra(MercadoEspecificoActivity.EXTRA_ENDERECO, mercado.endereco)
                .putExtra(MercadoEspecificoActivity.EXTRA_LOGO, R.drawable.ic_pino_mercado)
        )
    }

    private fun abrirProduto(produto: ProdutoBuscado) {
        startActivity(
            Intent(this, ProdutoEspecificoActivity::class.java)
                .putExtra(ProdutoEspecificoActivity.EXTRA_ID_PRODUTO, produto.id)
                .putExtra(ProdutoEspecificoActivity.EXTRA_PRODUTO, produto.nome)
        )
    }

    // ---------------------------------------------------------------
    // Ajudantes
    // ---------------------------------------------------------------
    private fun limparResultados() {
        listaCategorias.removeAllViews()
        listaMercados.removeAllViews()
        listaProdutos.removeAllViews()
        tvTituloCategorias.visibility = View.GONE
        tvTituloMercados.visibility = View.GONE
        tvTituloProdutos.visibility = View.GONE
    }

    private fun mostrarStatus(texto: String) {
        tvStatusBusca.text = texto
        tvStatusBusca.visibility = View.VISIBLE
        tvStatusBusca.setOnClickListener(null)
    }

    // Mostra a mensagem de erro; ao tocar nela, tenta buscar de novo
    private fun mostrarErro(texto: String) {
        tvStatusBusca.text = getString(R.string.erro_buscar)
        tvStatusBusca.visibility = View.VISIBLE
        tvStatusBusca.setOnClickListener { iniciarBusca(texto, abrirSeUnico = false) }
    }
}