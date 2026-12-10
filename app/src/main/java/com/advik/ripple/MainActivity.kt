package com.advik.ripple

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.InputType
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    companion object {
        private const val REQUEST_AUDIO_PERMISSION = 101
        private const val PREFS_NAME = "ripple_prefs"
        private const val KEY_API_KEY = "gemini_api_key"
        private const val KEY_CLOCK_MODE = "clock_mode"
        private const val GEMINI_MODEL = "gemini-2.5-flash"
    }

    private lateinit var rippleEyesView: RippleEyesView
    private lateinit var statusPill: TextView
    private lateinit var controlsButton: Button

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var isTtsReady = false
    private var isListeningForCommand = false
    private var isBusy = false
    private var clockMode = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private val networkExecutor = Executors.newSingleThreadExecutor()

    private val wakeWords = listOf(
        "hey ripple",
        "hi ripple",
        "hello ripple",
        "hey riple",
        "hey rebel",
        "hey triple",
        "hey apple",
        "ripple",
        "riple"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        enableImmersiveMode()

        rippleEyesView = findViewById(R.id.rippleEyesView)
        statusPill = findViewById(R.id.statusPill)
        controlsButton = findViewById(R.id.controlsButton)

        clockMode = getPrefs().getBoolean(KEY_CLOCK_MODE, false)
        if (clockMode) {
            rippleEyesView.setMood(RippleEyesView.Mood.CLOCK)
            updateStatus("CLOCK MODE")
        } else {
            rippleEyesView.setMood(RippleEyesView.Mood.IDLE)
            updateStatus("IDLE • SAY HEY RIPPLE")
        }

        controlsButton.setOnClickListener {
            showControlsDialog()
        }

        tts = TextToSpeech(this, this)

        if (hasAudioPermission()) {
            initSpeechRecognizer()
        } else {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.RECORD_AUDIO),
                REQUEST_AUDIO_PERMISSION
            )
        }
    }

    private fun getPrefs() = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun enableImmersiveMode() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    private fun hasAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_AUDIO_PERMISSION) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                initSpeechRecognizer()
            } else {
                updateStatus("MIC PERMISSION NEEDED")
                Toast.makeText(this, "Microphone permission is required for voice", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.US
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    mainHandler.post {
                        rippleEyesView.setSpeaking(true)
                        rippleEyesView.setMood(RippleEyesView.Mood.HAPPY)
                        updateStatus("SPEAKING...")
                    }
                }

                override fun onDone(utteranceId: String?) {
                    mainHandler.post {
                        rippleEyesView.setSpeaking(false)
                        isBusy = false
                        isListeningForCommand = false
                        returnToRestState()
                        scheduleRecognizerRestart(350L)
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    mainHandler.post {
                        rippleEyesView.setSpeaking(false)
                        isBusy = false
                        isListeningForCommand = false
                        returnToRestState()
                        scheduleRecognizerRestart(500L)
                    }
                }
            })
            isTtsReady = true
        }
    }

    private fun initSpeechRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            updateStatus("SPEECH RECOGNIZER UNAVAILABLE")
            return
        }
        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (!isBusy) {
                        if (isListeningForCommand) {
                            updateStatus("LISTENING TO COMMAND...")
                        } else if (!clockMode) {
                            updateStatus("IDLE • SAY HEY RIPPLE")
                        }
                    }
                }

                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    if (!isBusy) {
                        scheduleRecognizerRestart(600L)
                    }
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val heard = matches?.firstOrNull()?.trim().orEmpty()
                    if (heard.isNotEmpty() && !isBusy) {
                        handleRecognizedSpeech(heard)
                    }
                    if (!isBusy) {
                        scheduleRecognizerRestart(250L)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val partial = matches?.firstOrNull()?.trim().orEmpty()
                    if (!isBusy && !isListeningForCommand && partial.isNotEmpty()) {
                        val lower = partial.lowercase(Locale.US)
                        if (wakeWords.any { lower.contains(it) }) {
                            enterCommandListeningMode()
                        }
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
        startListeningLoop()
    }

    private fun startListeningLoop() {
        if (!hasAudioPermission() || isBusy) return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        try {
            speechRecognizer?.startListening(intent)
        } catch (_: Exception) {
            scheduleRecognizerRestart(800L)
        }
    }

    private fun scheduleRecognizerRestart(delayMs: Long) {
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({
            if (!isFinishing && !isDestroyed && !isBusy) {
                startListeningLoop()
            }
        }, delayMs)
    }

    private fun enterCommandListeningMode() {
        isListeningForCommand = true
        rippleEyesView.setMood(RippleEyesView.Mood.LISTENING)
        updateStatus("LISTENING...")
    }

    private fun handleRecognizedSpeech(text: String) {
        val lower = text.lowercase(Locale.US)

        if (!isListeningForCommand) {
            val matchedWake = wakeWords.firstOrNull { lower.contains(it) }
            if (matchedWake != null) {
                val afterWake = lower.substringAfter(matchedWake).trim()
                if (afterWake.isNotEmpty()) {
                    processUserCommand(afterWake)
                } else {
                    enterCommandListeningMode()
                    speak("Yes?")
                }
            }
            return
        }

        processUserCommand(text)
    }

    private fun processUserCommand(command: String) {
        val lower = command.lowercase(Locale.US)
        if (lower.contains("what time") || lower.contains("current time") || lower == "time") {
            isBusy = true
            val nowText = SimpleDateFormat("h:mm a", Locale.US).format(Date())
            speak("It is $nowText.")
            return
        }

        val apiKey = getPrefs().getString(KEY_API_KEY, "").orEmpty().trim()
        if (apiKey.isEmpty()) {
            isBusy = true
            rippleEyesView.setMood(RippleEyesView.Mood.CURIOUS)
            speak("Please add your Gemini API key in Controls first.")
            return
        }

        isBusy = true
        isListeningForCommand = false
        rippleEyesView.setMood(RippleEyesView.Mood.THINKING)
        updateStatus("THINKING...")

        networkExecutor.execute {
            val reply = queryGemini(apiKey, command)
            mainHandler.post {
                if (!isFinishing && !isDestroyed) {
                    speak(reply)
                }
            }
        }
    }

    private fun queryGemini(apiKey: String, prompt: String): String {
        return try {
            val endpoint = URL(
                "https://generativelanguage.googleapis.com/v1beta/models/$GEMINI_MODEL:generateContent?key=$apiKey"
            )
            val conn = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                doOutput = true
                connectTimeout = 15000
                readTimeout = 20000
            }

            val systemInstruction =
                "You are Ripple, a helpful, concise desk companion. Reply in short plain English sentences suitable for text-to-speech. Do not use emojis or markdown formatting."

            val body = JSONObject().apply {
                put(
                    "system_instruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemInstruction))
                    )
                )
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", prompt))
                        )
                    )
                )
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body.toString())
                writer.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            conn.disconnect()

            if (code !in 200..299) {
                return "Sorry, I had trouble reaching Gemini."
            }

            val json = JSONObject(raw)
            val candidates = json.optJSONArray("candidates")
            val content = candidates?.optJSONObject(0)?.optJSONObject("content")
            val parts = content?.optJSONArray("parts")
            val replyText = parts?.optJSONObject(0)?.optString("text")?.trim().orEmpty()

            if (replyText.isEmpty()) {
                "I did not catch a response."
            } else {
                replyText
                    .replace(Regex("[*_`#]"), "")
                    .replace(Regex("[\\p{So}\\p{Cn}]"), "")
                    .trim()
            }
        } catch (_: Exception) {
            "Network error while contacting Gemini."
        }
    }

    private fun speak(message: String) {
        if (!isTtsReady || tts == null) {
            isBusy = false
            returnToRestState()
            scheduleRecognizerRestart(300L)
            return
        }
        val utteranceId = UUID.randomUUID().toString()
        tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    private fun returnToRestState() {
        if (clockMode) {
            rippleEyesView.setMood(RippleEyesView.Mood.CLOCK)
            updateStatus("CLOCK MODE")
        } else {
            rippleEyesView.setMood(RippleEyesView.Mood.IDLE)
            updateStatus("IDLE • SAY HEY RIPPLE")
        }
    }

    private fun updateStatus(label: String) {
        statusPill.text = label
    }

    private fun showControlsDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 16)
        }

        val apiInput = EditText(this).apply {
            hint = "Gemini API Key"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(getPrefs().getString(KEY_API_KEY, "").orEmpty())
        }

        val clockToggleBtn = Button(this).apply {
            text = if (clockMode) "Switch to Eyes Mode" else "Switch to Clock Mode"
            setOnClickListener {
                clockMode = !clockMode
                getPrefs().edit().putBoolean(KEY_CLOCK_MODE, clockMode).apply()
                returnToRestState()
                text = if (clockMode) "Switch to Eyes Mode" else "Switch to Clock Mode"
            }
        }

        container.addView(apiInput)
        container.addView(clockToggleBtn)

        AlertDialog.Builder(this)
            .setTitle("Ripple Controls")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                getPrefs().edit().putString(KEY_API_KEY, apiInput.text.toString().trim()).apply()
                Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        speechRecognizer?.destroy()
        tts?.stop()
        tts?.shutdown()
        networkExecutor.shutdown()
        super.onDestroy()
    }
}
