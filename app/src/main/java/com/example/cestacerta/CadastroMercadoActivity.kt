package com.example.cestacerta

import android.content.Intent
import android.location.Address
import android.location.Geocoder
import android.os.Bundle
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import io.github.jan.supabase.postgrest.from
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Resposta do ViaCEP (só os campos usados). Para CEP inexistente ele responde {"erro": true}.
@Serializable
private data class EnderecoViaCep(
    val logradouro: String = "",
    val bairro: String = "",
    val localidade: String = "",
    val erro: Boolean = false
)

// O ViaCEP manda outros campos (uf, ibge, ddd...) que não usamos
private val jsonViaCep = Json { ignoreUnknownKeys = true }

class CadastroMercadoActivity : AppCompatActivity() {
    private lateinit var etNomeEmpresa: EditText
    private lateinit var etCnpj: EditText
    private lateinit var etCep: EditText
    private lateinit var etRua: EditText
    private lateinit var etBairro: EditText
    private lateinit var etCidade: EditText
    private lateinit var tvSelecioneMapa: TextView

    // Local escolhido no mapa (latitude, longitude). Se existir, é usado no lugar
    // de procurar as coordenadas pelo endereço digitado.
    private var localDoMapa: Pair<Double, Double>? = null

    // Último CEP consultado no ViaCEP (evita buscar o mesmo CEP de novo)
    private var ultimoCepBuscado = ""

    private val selecionarLocal =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { resultado ->
            val dados = resultado.data
            if (resultado.resultCode != RESULT_OK || dados == null) return@registerForActivityResult
            localDoMapa = Pair(
                dados.getDoubleExtra(SelecionarLocalActivity.RESULTADO_LATITUDE, 0.0),
                dados.getDoubleExtra(SelecionarLocalActivity.RESULTADO_LONGITUDE, 0.0)
            )
            tvSelecioneMapa.setText(R.string.local_selecionado)

            // Preenche os campos com o endereço do ponto escolhido (quando o Android descobriu)
            dados.getStringExtra(SelecionarLocalActivity.RESULTADO_RUA)?.let { etRua.setText(it) }
            dados.getStringExtra(SelecionarLocalActivity.RESULTADO_BAIRRO)?.let { etBairro.setText(it) }
            dados.getStringExtra(SelecionarLocalActivity.RESULTADO_CIDADE)?.let { etCidade.setText(it) }
            dados.getStringExtra(SelecionarLocalActivity.RESULTADO_CEP)?.let {
                // Marca este CEP como já tratado, para a busca do ViaCEP não
                // sobrescrever a rua (com número) que veio do mapa
                ultimoCepBuscado = it.filter { c -> c.isDigit() }
                etCep.setText(it)
            }
            Toast.makeText(this, getString(R.string.confira_endereco), Toast.LENGTH_SHORT).show()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_cadastro_mercado)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.cadastro_mercado)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        etNomeEmpresa = findViewById(R.id.etNomeEmpresa)
        etCnpj = findViewById(R.id.etCnpj)
        etCep = findViewById(R.id.etCep)
        etRua = findViewById(R.id.etRua)
        etBairro = findViewById(R.id.etBairro)
        etCidade = findViewById(R.id.etCidade)

        // Com os 8 números do CEP digitados, preenche rua, bairro e cidade sozinho
        etCep.doAfterTextChanged { texto ->
            val cep = texto.toString().filter { it.isDigit() }
            if (cep.length == 8 && cep != ultimoCepBuscado) {
                ultimoCepBuscado = cep
                lifecycleScope.launch { preencherPeloCep(cep) }
            }
        }

        tvSelecioneMapa = findViewById(R.id.tvSelecioneMapa)
        findViewById<LinearLayout>(R.id.cardMapa).setOnClickListener { abrirMapa() }

        val btnCadastrar = findViewById<MaterialButton>(R.id.btnCadastrar)
        btnCadastrar.setOnClickListener {
            if (validarCampos()) cadastrar(btnCadastrar)
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            supabase.auth.awaitInitialization()
            if (!estaLogado()) {
                Toast.makeText(this@CadastroMercadoActivity, getString(R.string.erro_login_cadastrar_mercado), Toast.LENGTH_SHORT).show()
                startActivity(Intent(this@CadastroMercadoActivity, LoginActivity::class.java))
                finish()
            }
        }
    }

    private fun cadastrar(botao: MaterialButton) {
        val cnpj = etCnpj.text.toString().filter { it.isDigit() }.ifEmpty { null }
        val cep = etCep.text.toString().filter { it.isDigit() }
        val endereco = listOf(etRua, etBairro, etCidade)
            .map { it.text.toString().trim() }
            .plus(cep)
            .filter { it.isNotEmpty() }
            .joinToString(", ")

        botao.isEnabled = false
        lifecycleScope.launch {
            try {
                supabase.auth.awaitInitialization()
                val usuario = supabase.auth.currentUserOrNull()
                if (usuario == null) {
                    mostrar(getString(R.string.erro_conta_vendedor_mercado))
                    return@launch
                }

                // Coordenadas: as do mapa, se o vendedor escolheu; senão, pelo endereço digitado
                val (latitude, longitude) = localDoMapa
                    ?: buscarCoordenadas(endereco)?.let { Pair(it.latitude, it.longitude) }
                    ?: run {
                        mostrar(getString(R.string.erro_endereco_nao_encontrado))
                        return@launch
                    }

                supabase.from("empresas").insert(
                    NovaEmpresa(
                        vendedorId = usuario.id,
                        nome = etNomeEmpresa.text.toString().trim(),
                        cnpj = cnpj,
                        endereco = endereco,
                        latitude = latitude,
                        longitude = longitude
                    )
                )
                mostrar(getString(R.string.mercado_cadastrado))
                finish()
            } catch (e: CancellationException) {
                throw e
            } catch (e: PostgrestRestException) {
                mostrar(
                    when (e.code) {
                        "23505" -> getString(R.string.erro_cnpj_existente)
                        "42501" -> getString(R.string.erro_apenas_vendedor_mercado)
                        else -> getString(R.string.erro_cadastrar_mercado)
                    }
                )
            } catch (e: Exception) {
                mostrar(getString(R.string.erro_conexao))
            } finally {
                botao.isEnabled = true
            }
        }
    }

    // Consulta o CEP no ViaCEP (serviço público e gratuito dos Correios)
    // e preenche os campos. Se falhar, o vendedor só digita o endereço à mão.
    private suspend fun preencherPeloCep(cep: String) {
        val endereco = try {
            withContext(Dispatchers.IO) {
                val conexao = URL("https://viacep.com.br/ws/$cep/json/").openConnection() as HttpURLConnection
                conexao.connectTimeout = 5000
                conexao.readTimeout = 5000
                try {
                    val resposta = conexao.inputStream.bufferedReader().use { it.readText() }
                    jsonViaCep.decodeFromString<EnderecoViaCep>(resposta)
                } finally {
                    conexao.disconnect()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return // sem internet ou serviço fora do ar: segue com o preenchimento manual
        }

        if (endereco.erro) {
            etCep.error = getString(R.string.erro_cep_nao_encontrado)
            return
        }
        // A rua vem sem número: deixa o cursor no fim para o vendedor completar
        if (endereco.logradouro.isNotBlank()) etRua.setText("${endereco.logradouro}, ")
        if (endereco.bairro.isNotBlank()) etBairro.setText(endereco.bairro)
        if (endereco.localidade.isNotBlank()) etCidade.setText(endereco.localidade)
        etRua.requestFocus()
        etRua.setSelection(etRua.text.length)
        Toast.makeText(this, getString(R.string.endereco_preenchido), Toast.LENGTH_SHORT).show()
    }

    private fun abrirMapa() {
        if (BuildConfig.MAPS_API_KEY.isBlank()) {
            Toast.makeText(this, getString(R.string.erro_mapa_nao_configurado), Toast.LENGTH_SHORT).show()
            return
        }
        val abrir = Intent(this, SelecionarLocalActivity::class.java)
        val local = localDoMapa
        if (local != null) {
            abrir.putExtra(SelecionarLocalActivity.EXTRA_LATITUDE_INICIAL, local.first)
            abrir.putExtra(SelecionarLocalActivity.EXTRA_LONGITUDE_INICIAL, local.second)
        } else {
            // Começa o mapa perto do que já foi digitado
            val digitado = listOf(etRua, etBairro, etCidade)
                .map { it.text.toString().trim() }
                .filter { it.isNotEmpty() }
                .joinToString(", ")
            abrir.putExtra(SelecionarLocalActivity.EXTRA_ENDERECO_INICIAL, digitado)
        }
        selecionarLocal.launch(abrir)
    }

    // Devolve null se o endereço não for encontrado ou se o aparelho não tiver o serviço
    @Suppress("DEPRECATION") // a versão nova de getFromLocationName só existe a partir do Android 13
    private suspend fun buscarCoordenadas(endereco: String): Address? =
        try {
            withContext(Dispatchers.IO) {
                if (!Geocoder.isPresent()) return@withContext null
                Geocoder(this@CadastroMercadoActivity, Locale("pt", "BR"))
                    .getFromLocationName(endereco, 1)
                    ?.firstOrNull()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

    private fun mostrar(mensagem: String) {
        Toast.makeText(this, mensagem, Toast.LENGTH_LONG).show()
    }

    private fun validarCampos(): Boolean {
        val obrigatorios = listOf(
            etNomeEmpresa to getString(R.string.erro_informe_nome_empresa),
            etRua to getString(R.string.erro_informe_rua),
            etBairro to getString(R.string.erro_informe_bairro),
            etCidade to getString(R.string.erro_informe_cidade)
        )
        for ((campo, mensagem) in obrigatorios) {
            if (campo.text.toString().isBlank()) {
                campo.error = mensagem
                campo.requestFocus()
                return false
            }
        }

        val cnpj = etCnpj.text.toString().filter { it.isDigit() }
        if (cnpj.isNotEmpty() && cnpj.length != 14) {
            etCnpj.error = getString(R.string.erro_cnpj_tamanho)
            etCnpj.requestFocus()
            return false
        }
        val cep = etCep.text.toString().filter { it.isDigit() }
        if (cep.isNotEmpty() && cep.length != 8) {
            etCep.error = getString(R.string.erro_cep_tamanho)
            etCep.requestFocus()
            return false
        }
        return true
    }
}