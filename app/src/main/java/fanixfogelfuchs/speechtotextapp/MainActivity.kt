package fanixfogelfuchs.speechtotextapp
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import java.io.File
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var textViewResult: TextView
    private lateinit var textViewLLMResponse: TextView
    private lateinit var buttonSpeak: Button

    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private val REQUEST_AUDIO_PERMISSION_CODE = 1

    // LLM Variablen
    private var llmInference: LlmInference? = null
    private var isModelLoaded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        textViewResult = findViewById(R.id.textViewResult)
        textViewLLMResponse = findViewById(R.id.textViewLLMResponse)
        buttonSpeak = findViewById(R.id.buttonSpeak)

        // LLM im Hintergrund initialisieren
        initGemmaModel()

        buttonSpeak.setOnClickListener {
            if (!isModelLoaded) {
                Toast.makeText(this, "Modell lädt noch, bitte warten...", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            if (isListening) {
                stopListening()
            } else {
                checkPermissionAndStart()
            }
        }
    }

    private fun initGemmaModel() {
        textViewLLMResponse.text = "Lade Gemma-4-E2B (Lokales LLM)..."

        thread {
            try {
                // 1. Name der Datei in deinen 'assets' (bitte prüfen!)
                val modelName = "gemma.litertlm"
                val modelFile = File(filesDir, modelName)

                // 2. Datei aus Assets in den internen Speicher kopieren
                if (!modelFile.exists()) {
                    assets.open(modelName).use { input ->
                        modelFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                }

                // 3. Konfiguration (Korrigierte Methode)
                val options = LlmInference.LlmInferenceOptions.builder()
                    .setModelPath(modelFile.absolutePath)
                    // .setTemperature(0.7f) // REMOVE THIS: Not supported in the builder
                    // .setMaxTokens(1024)   // REMOVE THIS: Not supported in the builder
                    .build()

                llmInference = LlmInference.createFromOptions(this, options)
                isModelLoaded = true

                runOnUiThread {
                    textViewLLMResponse.text = "Gemma-4 startbereit! Sprich mit mir."
                }
            } catch (e: Exception) {
                e.printStackTrace()
                runOnUiThread {
                    textViewLLMResponse.text = "Fehler beim Laden: ${e.localizedMessage}"
                }
            }
        }
    }

    private fun checkPermissionAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO_PERMISSION_CODE)
        } else {
            startListening()
        }
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "Spracherkennung nicht verfügbar", Toast.LENGTH_SHORT).show()
            return
        }

        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }

        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                textViewResult.text = "Ich höre zu..."
                buttonSpeak.text = "Aufnahme beenden"
                isListening = true
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                textViewResult.text = "Fehler bei der Erkennung (Code: $error)"
                resetButtonState()
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) {
                    val recognizedText = matches[0]
                    textViewResult.text = recognizedText

                    // HIER übergeben wir den Text an Gemma!
                    sendToGemma(recognizedText)
                }
                resetButtonState()
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) {
                    textViewResult.text = matches[0]
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        speechRecognizer?.startListening(intent)
    }

    private fun sendToGemma(prompt: String) {
        textViewLLMResponse.text = "Gemma denkt nach..."

        // Inference muss zwingend im Hintergrundthread laufen (UI-Thread würde einfrieren)
        thread {
            try {
                // Wir nutzen die synchrone Variante für eine einfache Ausgabe.
                // Für Streaming (Wort für Wort) nutzt man 'generateResponseAsync'.
                val response = llmInference?.generateResponse(prompt)

                runOnUiThread {
                    textViewLLMResponse.text = response ?: "Keine Antwort erhalten."
                }
            } catch (e: Exception) {
                runOnUiThread {
                    textViewLLMResponse.text = "Fehler bei der AI-Verarbeitung: ${e.localizedMessage}"
                }
            }
        }
    }

    private fun stopListening() {
        speechRecognizer?.stopListening()
        resetButtonState()
    }

    private fun resetButtonState() {
        isListening = false
        buttonSpeak.text = "Aufnahme starten"
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_AUDIO_PERMISSION_CODE && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startListening()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        speechRecognizer?.destroy()
        llmInference?.close() // Ressourcen des LLMs sauber freigeben
    }
}