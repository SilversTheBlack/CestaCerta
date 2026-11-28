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
import kotlinx.coroutines.launch

class CategoriaActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_CATEGORIA = "categoria"
        private const val LIMITE_MERCADOS = 20
    }

    private val formatoReal = NumberFormat.getCurrencyInstance(Locale("pt", "BR"))

    private lateinit var nomeCategoria: String
    private lateinit var listaRanking: LinearLayout
    private lateinit var tvStatusRanking: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_categoria)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.categoria)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        nomeCategoria = intent.getStringExtra(EXTRA_CATEGORIA) ?: "Higiene"
        findViewById<TextView>(R.id.txtCategoria).text = nomeCategoria

        val campoBusca = findViewById<EditText>(R.id.campoBusca)
        campoBusca.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                val texto = campoBusca.text.toString().trim()
                if (texto.isNotEmpty()) {
                    val abrir = Intent(this, ProdutoEspecificoActivity::class.java)
                    abrir.putExtra(ProdutoEspecificoActivity.EXTRA_PRODUTO, texto)
                    startActivity(abrir)
                }
                true
            } else {
                false
            }
        }

        listaRanking = findViewById(R.id.listaRanking)
        tvStatusRanking = findViewById(R.id.tvStatusRanking)

        lifecycleScope.launch { carregarRanking() }

        configurarBarraInferior()
    }

    private suspend fun carregarRanking() {
        mostrarStatus(getString(R.string.carregando_mercados))
        try {
            // PASSO 1: descobrir o id da categoria a partir do nome que veio da tela anterior.
            // SQL equivalente: select id, nome, icone from categorias where nome ilike 'Higiene' limit 1
            // (ilike = igual, mas sem diferenciar maiúsculas de minúsculas)
            val categoria = supabase.from("categorias")
                .select(Columns.list("id", "nome", "icone")) {
                    filter { ilike("nome", nomeCategoria) }
                    limit(1)
                }
                .decodeSingleOrNull<Categoria>()

            if (categoria == null) {
                mostrarStatus(getString(R.string.erro_categoria_nao_encontrada, nomeCategoria))
                return
            }

            // PASSO 2: média de preço da categoria em cada mercado, da menor para a maior.
            // SQL equivalente:
            //   select empresa_id, media_preco from resumo_mercado
            //   where categoria_id = ? order by media_preco limit 20
            val medias = supabase.from("resumo_mercado")
                .select(Columns.list("empresa_id", "media_preco")) {
                    filter { eq("categoria_id", categoria.id) }
                    order("media_preco", Order.ASCENDING)
                    limit(LIMITE_MERCADOS.toLong())
                }
                .decodeList<MediaCategoriaMercado>()

            // PASSO 3: nome e endereço desses mercados.
            // SQL equivalente: select id, nome, endereco from empresas where id in (...)
            val mercados = if (medias.isEmpty()) emptyMap() else supabase.from("empresas")
                .select(Columns.list("id", "nome", "endereco")) {
                    filter { isIn("id", medias.map { it.empresaId }) }
                }
                .decodeList<Mercado>()
                .associateBy { it.id }

            // PASSO 4: criar um card para cada mercado, na ordem das médias
            listaRanking.removeAllViews()
            var posicao = 0
            for (media in medias) {
                val mercado = mercados[media.empresaId] ?: continue
                listaRanking.addView(criarCardMercado(mercado, media.mediaPreco, posicao))
                posicao++
            }
            if (posicao == 0) {
                mostrarStatus(getString(R.string.categoria_sem_precos))
            } else {
                tvStatusRanking.visibility = View.GONE
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mostrarErro()
        }
    }

    private fun criarCardMercado(mercado: Mercado, mediaPreco: Double, posicao: Int): View {
        // Reaproveita o molde item_mercado_preco.xml (o mesmo usado na tela de Produto Específico)
        val card = layoutInflater.inflate(R.layout.item_mercado_preco, listaRanking, false)

        card.findViewById<ImageView>(R.id.ivLogoMercado).setImageResource(R.drawable.ic_pino_mercado)
        card.findViewById<TextView>(R.id.tvNomeMercado).text = mercado.nome
        card.findViewById<TextView>(R.id.tvPreco).text = formatoReal.format(mediaPreco)

        // No design original o 1º card fica a 12dp do cabeçalho (o molde usa 22dp entre cards)
        if (posicao == 0) {
            (card.layoutParams as ViewGroup.MarginLayoutParams).topMargin =
                (12 * resources.displayMetrics.density).toInt()
        }

        card.setOnClickListener {
            val abrir = Intent(this, MercadoEspecificoActivity::class.java)
            abrir.putExtra(MercadoEspecificoActivity.EXTRA_ID, mercado.id)
            abrir.putExtra(MercadoEspecificoActivity.EXTRA_NOME, mercado.nome)
            abrir.putExtra(MercadoEspecificoActivity.EXTRA_ENDERECO, mercado.endereco)
            abrir.putExtra(MercadoEspecificoActivity.EXTRA_LOGO, R.drawable.ic_pino_mercado)
            startActivity(abrir)
        }
        return card
    }

    private fun mostrarStatus(texto: String) {
        tvStatusRanking.text = texto
        tvStatusRanking.visibility = View.VISIBLE
        tvStatusRanking.setOnClickListener(null)
    }

    // Mostra a mensagem de erro; ao tocar nela, tenta carregar de novo
    private fun mostrarErro() {
        tvStatusRanking.text = getString(R.string.erro_carregar_tentar)
        tvStatusRanking.visibility = View.VISIBLE
        tvStatusRanking.setOnClickListener {
            lifecycleScope.launch { carregarRanking() }
        }
    }
}
