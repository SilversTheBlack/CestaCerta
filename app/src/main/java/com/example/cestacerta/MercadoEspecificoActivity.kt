package com.example.cestacerta

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MarkerOptions
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class MercadoEspecificoActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_ID = "id_mercado"
        const val EXTRA_NOME = "nome_mercado"
        const val EXTRA_LOGO = "logo_mercado"
        const val EXTRA_ENDERECO = "endereco_mercado"
    }

    private val formatoReal = NumberFormat.getCurrencyInstance(Locale("pt", "BR"))

    // Dados do mercado: começam com o que veio da tela anterior
    // e são atualizados com o que vier do banco
    private var idMercado: Long? = null
    private lateinit var nomeMercado: String
    private lateinit var enderecoMercado: String
    private var logoMercado = 0

    private lateinit var tvNomeMercado: TextView
    private lateinit var tvEnderecoMercado: TextView
    private lateinit var listaCategorias: LinearLayout
    private lateinit var tvStatusCategorias: TextView
    private lateinit var mapaLoja: MapView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_mercado_especifico)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.mercado_especifico)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        // -1 = a tela anterior não mandou o id (ex.: telas que ainda usam dados fixos)
        idMercado = intent.getLongExtra(EXTRA_ID, -1L).takeIf { it > 0 }
        nomeMercado = intent.getStringExtra(EXTRA_NOME) ?: ""
        enderecoMercado = intent.getStringExtra(EXTRA_ENDERECO) ?: nomeMercado
        logoMercado = intent.getIntExtra(EXTRA_LOGO, R.drawable.ic_pino_mercado)

        tvNomeMercado = findViewById(R.id.tvNomeMercado)
        tvNomeMercado.text = nomeMercado
        tvEnderecoMercado = findViewById(R.id.tvEnderecoMercado)
        tvEnderecoMercado.text = intent.getStringExtra(EXTRA_ENDERECO) ?: ""
        findViewById<ImageView>(R.id.ivLogoMercado).setImageResource(logoMercado)

        listaCategorias = findViewById(R.id.listaCategorias)
        tvStatusCategorias = findViewById(R.id.tvStatusCategorias)

        findViewById<LinearLayout>(R.id.cardComoChegar).setOnClickListener {
            abrirNoMaps(enderecoMercado)
        }

        // O MapView precisa receber o ciclo de vida da tela (onCreate, onResume, ...)
        mapaLoja = findViewById(R.id.mapaLoja)
        mapaLoja.onCreate(savedInstanceState)

        lifecycleScope.launch { carregarMercado() }

        configurarBarraInferior()
    }

    override fun onStart() { super.onStart(); mapaLoja.onStart() }
    override fun onResume() { super.onResume(); mapaLoja.onResume() }
    override fun onPause() { mapaLoja.onPause(); super.onPause() }
    override fun onStop() { mapaLoja.onStop(); super.onStop() }
    override fun onDestroy() { mapaLoja.onDestroy(); super.onDestroy() }
    override fun onLowMemory() { super.onLowMemory(); mapaLoja.onLowMemory() }

    // Mostra o mapinha com o marcador do mercado (se a chave do Maps estiver configurada).
    // Sem chave, fica a imagem fixa de antes.
    private fun mostrarNoMapa(latitude: Double, longitude: Double) {
        if (BuildConfig.MAPS_API_KEY.isBlank()) return
        val local = LatLng(latitude, longitude)
        mapaLoja.getMapAsync { mapa ->
            mapa.clear()
            mapa.addMarker(MarkerOptions().position(local).title(nomeMercado))
            mapa.moveCamera(CameraUpdateFactory.newLatLngZoom(local, 15f))
            mapa.uiSettings.isMapToolbarEnabled = false
            // No modo lite o mapa "engole" o toque: repassa para abrir o Google Maps
            mapa.setOnMapClickListener { abrirNoMaps(enderecoMercado) }
            mapa.setOnMarkerClickListener { abrirNoMaps(enderecoMercado); true }
            mapaLoja.visibility = View.VISIBLE
        }
    }

    // Ao voltar da tela de produtos, atualiza as médias (o dono pode ter cadastrado algo)
    override fun onRestart() {
        super.onRestart()
        lifecycleScope.launch { carregarMercado() }
    }

    private suspend fun carregarMercado() {
        mostrarStatus(getString(R.string.carregando_categorias))
        try {
            // PASSO 1: buscar os dados do mercado (e quem é o dono).
            // Pelo id quando a tela anterior mandou; senão, pelo nome.
            // SQL: select id, nome, endereco, latitude, longitude, vendedor_id
            //      from empresas where id = ? (ou nome ilike ?) limit 1
            val mercado = supabase.from("empresas")
                .select(Columns.list("id", "nome", "endereco", "latitude", "longitude", "vendedor_id")) {
                    filter {
                        val id = idMercado
                        if (id != null) eq("id", id) else ilike("nome", nomeMercado)
                    }
                    limit(1)
                }
                .decodeSingleOrNull<MercadoComDono>()

            if (mercado == null) {
                mostrarStatus(getString(R.string.erro_mercado_nao_encontrado))
                return
            }

            idMercado = mercado.id
            nomeMercado = mercado.nome
            enderecoMercado = mercado.endereco
            tvNomeMercado.text = mercado.nome
            tvEnderecoMercado.text = mercado.endereco
            mostrarNoMapa(mercado.latitude, mercado.longitude)

            // PASSO 2: média de preço de cada categoria nesse mercado.
            // SQL: select categoria_id, categoria_nome, media_preco, qtd_produtos
            //      from resumo_mercado where empresa_id = ? order by categoria_nome
            val resumo = supabase.from("resumo_mercado")
                .select(Columns.list("categoria_id", "categoria_nome", "media_preco", "qtd_produtos")) {
                    filter { eq("empresa_id", mercado.id) }
                    order("categoria_nome", Order.ASCENDING)
                }
                .decodeList<ResumoMercado>()

            // PASSO 3: o dono do mercado vê TODAS as categorias (até as vazias),
            // para conseguir cadastrar o primeiro produto de cada uma.
            // Os outros usuários veem só as categorias que têm produtos.
            supabase.auth.awaitInitialization()
            val souDono = mercado.vendedorId == supabase.auth.currentUserOrNull()?.id
            val linhas: List<Pair<String, Double?>> = if (souDono) {
                // SQL: select id, nome, icone from categorias order by nome
                val medias = resumo.associate { it.categoriaNome to it.mediaPreco }
                supabase.from("categorias")
                    .select(Columns.list("id", "nome", "icone")) {
                        order("nome", Order.ASCENDING)
                    }
                    .decodeList<Categoria>()
                    .map { it.nome to medias[it.nome] }
            } else {
                resumo.map { it.categoriaNome to it.mediaPreco }
            }

            // PASSO 4: criar um item para cada categoria
            listaCategorias.removeAllViews()
            linhas.forEachIndexed { posicao, (nome, media) ->
                listaCategorias.addView(criarItemCategoria(nome, media, posicao))
            }
            if (linhas.isEmpty()) {
                mostrarStatus(getString(R.string.mercado_sem_precos))
            } else {
                tvStatusCategorias.visibility = View.GONE
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mostrarErro()
        }
    }

    // media == null: categoria ainda sem produtos neste mercado (só o dono vê)
    private fun criarItemCategoria(categoriaNome: String, media: Double?, posicao: Int): View {
        val linha = layoutInflater.inflate(R.layout.item_categoria_mercado, listaCategorias, false)

        linha.findViewById<ImageView>(R.id.ivIconeCategoria)
            .setImageResource(iconeDaCategoria(categoriaNome))
        linha.findViewById<TextView>(R.id.tvNomeCategoria).text = categoriaNome
        linha.findViewById<TextView>(R.id.tvMediaPreco).text =
            if (media != null) formatoReal.format(media) else getString(R.string.sem_produtos)

        // No design original o 1º item fica a 12dp do cabeçalho (o molde usa 20dp entre itens)
        if (posicao == 0) {
            (linha.layoutParams as ViewGroup.MarginLayoutParams).topMargin =
                (12 * resources.displayMetrics.density).toInt()
        }

        linha.setOnClickListener {
            val abrir = Intent(this, ProdutosMercadoActivity::class.java)
            abrir.putExtra(ProdutosMercadoActivity.EXTRA_ID_MERCADO, idMercado ?: -1L)
            abrir.putExtra(ProdutosMercadoActivity.EXTRA_NOME, nomeMercado)
            abrir.putExtra(ProdutosMercadoActivity.EXTRA_LOGO, logoMercado)
            abrir.putExtra(ProdutosMercadoActivity.EXTRA_CATEGORIA, categoriaNome)
            startActivity(abrir)
        }
        return linha
    }

    private fun mostrarStatus(texto: String) {
        tvStatusCategorias.text = texto
        tvStatusCategorias.visibility = View.VISIBLE
        tvStatusCategorias.setOnClickListener(null)
    }

    // Mostra a mensagem de erro; ao tocar nela, tenta carregar de novo
    private fun mostrarErro() {
        tvStatusCategorias.text = getString(R.string.erro_carregar_tentar)
        tvStatusCategorias.visibility = View.VISIBLE
        tvStatusCategorias.setOnClickListener {
            lifecycleScope.launch { carregarMercado() }
        }
    }

    private fun abrirNoMaps(endereco: String) {
        val uri = Uri.parse("https://www.google.com/maps/search/?api=1&query=" + Uri.encode(endereco))
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, getString(R.string.erro_sem_app_mapas), Toast.LENGTH_SHORT).show()
        }
    }
}