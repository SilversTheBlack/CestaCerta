package com.example.cestacerta

import android.content.Intent
import android.os.Bundle
import android.view.View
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
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class NotificacoesActivity : AppCompatActivity() {
    companion object {
        private const val LIMITE_NOTIFICACOES = 30
    }

    private val formatoReal = NumberFormat.getCurrencyInstance(Locale("pt", "BR"))
    private val formatoData = DateTimeFormatter.ofPattern("dd/MM")

    private lateinit var lista: LinearLayout
    private lateinit var tvStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_notificacoes)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.notificacoes)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        lista = findViewById(R.id.listaNotificacoes)
        tvStatus = findViewById(R.id.tvStatusNotificacoes)

        lifecycleScope.launch { carregarPromocoes() }

        configurarBarraInferior()
    }

    private suspend fun carregarPromocoes() {
        mostrarStatus(getString(R.string.carregando_promocoes))
        lista.visibility = View.GONE
        try {
            // Promoções que valem hoje, das mais recentes para as mais antigas.
            // SQL equivalente:
            //   select empresa_nome, produto_id, produto_nome, desconto
            //   from promocoes_ativas order by atualizado_em desc limit 30
            val promocoes = supabase.from("promocoes_ativas")
                .select(
                    Columns.list(
                        "empresa_nome", "produto_id", "produto_nome", "desconto",
                        "preco", "preco_promocional", "promocao_ate", "imagem_url"
                    )
                ) {
                    order("atualizado_em", Order.DESCENDING)
                    limit(LIMITE_NOTIFICACOES.toLong())
                }
                .decodeList<PromocaoAtiva>()

            lista.removeAllViews()
            promocoes.forEach { lista.addView(criarCartao(it)) }

            if (promocoes.isEmpty()) {
                mostrarStatus(getString(R.string.sem_promocoes))
            } else {
                tvStatus.visibility = View.GONE
                lista.visibility = View.VISIBLE
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mostrarErro()
        }
    }

    private fun criarCartao(promocao: PromocaoAtiva): View {
        val cartao = layoutInflater.inflate(R.layout.item_notificacao, lista, false)
        // Foto do produto em promoção (ícone genérico se ele não tiver foto)
        cartao.findViewById<ImageView>(R.id.ivLogoMercado).mostrarFotoProduto(promocao.imagemUrl)
        cartao.findViewById<TextView>(R.id.tvNomeMercado).text = promocao.empresaNome
        cartao.findViewById<TextView>(R.id.tvMensagem).text =
            getString(R.string.promo_desconto_em, promocao.desconto.toString(), promocao.produtoNome)

        // "R$ 3,50  (antes R$ 4,20) · até 12/12"
        val validade = promocao.promocaoAte
            ?.let { getString(R.string.promo_ate, LocalDate.parse(it).format(formatoData)) }
            ?: ""
        cartao.findViewById<TextView>(R.id.tvPrecos).text =
            getString(R.string.promo_precos, formatoReal.format(promocao.precoPromocional), formatoReal.format(promocao.preco), validade)

        // Abre o produto, que mostra em quais mercados ele está mais barato
        cartao.setOnClickListener {
            val abrir = Intent(this, ProdutoEspecificoActivity::class.java)
            abrir.putExtra(ProdutoEspecificoActivity.EXTRA_ID_PRODUTO, promocao.produtoId)
            abrir.putExtra(ProdutoEspecificoActivity.EXTRA_PRODUTO, promocao.produtoNome)
            startActivity(abrir)
        }
        return cartao
    }

    private fun mostrarStatus(texto: String) {
        tvStatus.text = texto
        tvStatus.visibility = View.VISIBLE
        tvStatus.setOnClickListener(null)
    }

    // Mostra a mensagem de erro; ao tocar nela, tenta carregar de novo
    private fun mostrarErro() {
        tvStatus.text = getString(R.string.erro_carregar_tentar)
        tvStatus.visibility = View.VISIBLE
        tvStatus.setOnClickListener {
            lifecycleScope.launch { carregarPromocoes() }
        }
    }
}
