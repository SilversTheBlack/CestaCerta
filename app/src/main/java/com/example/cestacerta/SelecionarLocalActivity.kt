package com.example.cestacerta

import android.content.Intent
import android.location.Address
import android.location.Geocoder
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.LatLng
import com.google.android.material.button.MaterialButton
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Tela onde o vendedor escolhe no mapa onde fica o mercado.
// Recebe (opcional) o endereço já digitado, para começar perto dele.
// Devolve a latitude/longitude do centro do mapa e, se o Android conseguir
// descobrir, a rua, o bairro, a cidade e o CEP daquele ponto.
class SelecionarLocalActivity : AppCompatActivity() {
    companion object {
        // Entrada
        const val EXTRA_ENDERECO_INICIAL = "endereco_inicial"
        const val EXTRA_LATITUDE_INICIAL = "latitude_inicial"
        const val EXTRA_LONGITUDE_INICIAL = "longitude_inicial"

        // Saída
        const val RESULTADO_LATITUDE = "latitude"
        const val RESULTADO_LONGITUDE = "longitude"
        const val RESULTADO_RUA = "rua"
        const val RESULTADO_BAIRRO = "bairro"
        const val RESULTADO_CIDADE = "cidade"
        const val RESULTADO_CEP = "cep"

        // Sem endereço: começa no centro de São Paulo, com a cidade inteira visível
        private val CENTRO_PADRAO = LatLng(-23.5505, -46.6333)
        private const val ZOOM_CIDADE = 11f
        private const val ZOOM_RUA = 17f
    }

    private lateinit var tvEndereco: TextView
    private var mapa: GoogleMap? = null
    private var enderecoAtual: Address? = null
    private var buscaEndereco: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_selecionar_local)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.selecionar_local)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        tvEndereco = findViewById(R.id.tvEnderecoEncontrado)

        val fragmento = supportFragmentManager.findFragmentById(R.id.mapa) as SupportMapFragment
        fragmento.getMapAsync { mapaPronto ->
            mapa = mapaPronto
            mapaPronto.uiSettings.isZoomControlsEnabled = true
            mapaPronto.uiSettings.isMapToolbarEnabled = false
            fragmento.view?.post { afastarDosCartoes(mapaPronto, fragmento) }
            // Toda vez que o mapa para de mexer, descobre o endereço do centro
            mapaPronto.setOnCameraIdleListener { descobrirEndereco(mapaPronto.cameraPosition.target) }
            posicionarInicio(mapaPronto)
        }

        findViewById<MaterialButton>(R.id.btnUsarLocal).setOnClickListener { devolverLocal() }
    }

    // Margem interna do mapa para o logo do Google e os botões de zoom não ficarem
    // escondidos atrás dos cartões de cima e de baixo.
    // A margem é IGUAL em cima e embaixo: o Google Maps usa o centro da área sem margem
    // como ponto escolhido, e ele precisa continuar no centro da tela, onde está o pino.
    private fun afastarDosCartoes(mapa: GoogleMap, fragmento: SupportMapFragment) {
        val areaMapa = fragmento.view ?: return
        val cardDica = findViewById<View>(R.id.cardDica)
        val cardInferior = findViewById<View>(R.id.cardInferior)
        val margemCima = cardDica.bottom - areaMapa.top
        val margemBaixo = areaMapa.bottom - cardInferior.top
        // + 12dp de folga: o logo do Google fica encostado na borda da margem
        val folga = (12 * resources.displayMetrics.density).toInt()
        val margem = maxOf(margemCima, margemBaixo, 0) + folga
        mapa.setPadding(0, margem, 0, margem)
    }

    // Começa no local já escolhido antes; senão, no endereço digitado; senão, em São Paulo
    private fun posicionarInicio(mapa: GoogleMap) {
        val lat = intent.getDoubleExtra(EXTRA_LATITUDE_INICIAL, Double.NaN)
        val lng = intent.getDoubleExtra(EXTRA_LONGITUDE_INICIAL, Double.NaN)
        if (!lat.isNaN() && !lng.isNaN()) {
            mapa.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lng), ZOOM_RUA))
            return
        }

        mapa.moveCamera(CameraUpdateFactory.newLatLngZoom(CENTRO_PADRAO, ZOOM_CIDADE))
        val endereco = intent.getStringExtra(EXTRA_ENDERECO_INICIAL)
        if (endereco.isNullOrBlank()) return
        lifecycleScope.launch {
            val achado = geocoder { getFromLocationName(endereco, 1)?.firstOrNull() }
            if (achado != null) {
                mapa.animateCamera(
                    CameraUpdateFactory.newLatLngZoom(LatLng(achado.latitude, achado.longitude), ZOOM_RUA)
                )
            }
        }
    }

    // Endereço do ponto no centro do mapa (só para mostrar e preencher os campos)
    private fun descobrirEndereco(ponto: LatLng) {
        buscaEndereco?.cancel()
        tvEndereco.text = "Procurando endereço..."
        buscaEndereco = lifecycleScope.launch {
            val achado = geocoder { getFromLocation(ponto.latitude, ponto.longitude, 1)?.firstOrNull() }
            enderecoAtual = achado
            tvEndereco.text = achado?.getAddressLine(0)
                ?: "Endereço não identificado — você pode preencher os campos depois."
        }
    }

    private fun devolverLocal() {
        val centro = mapa?.cameraPosition?.target ?: return
        val endereco = enderecoAtual
        val resultado = Intent()
            .putExtra(RESULTADO_LATITUDE, centro.latitude)
            .putExtra(RESULTADO_LONGITUDE, centro.longitude)
        if (endereco != null) {
            // Rua + número, quando o Android sabe o número
            val rua = listOfNotNull(endereco.thoroughfare, endereco.subThoroughfare).joinToString(" ")
            resultado.putExtra(RESULTADO_RUA, rua.ifBlank { null })
            resultado.putExtra(RESULTADO_BAIRRO, endereco.subLocality)
            resultado.putExtra(RESULTADO_CIDADE, endereco.locality ?: endereco.subAdminArea)
            resultado.putExtra(RESULTADO_CEP, endereco.postalCode)
        }
        setResult(RESULT_OK, resultado)
        finish()
    }

    // Roda o Geocoder fora da thread principal; devolve null se o serviço não existir ou falhar
    @Suppress("DEPRECATION") // a versão nova (com callback) só existe a partir do Android 13
    private suspend fun geocoder(consulta: Geocoder.() -> Address?): Address? =
        try {
            withContext(Dispatchers.IO) {
                // pt-BR: endereço em português ("Brasil", não "Brazil")
                if (Geocoder.isPresent()) Geocoder(this@SelecionarLocalActivity, Locale("pt", "BR")).consulta() else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
}
