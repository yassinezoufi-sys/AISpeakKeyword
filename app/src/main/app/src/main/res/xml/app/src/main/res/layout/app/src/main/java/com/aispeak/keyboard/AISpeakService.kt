package com.aispeak.keyboard

import android.inputmethodservice.InputMethodService
import android.media.MediaRecorder
import android.util.Base64
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class AISpeakService : InputMethodService() {

private val GEMINI_API_KEY = "YOUR_API_KEY_HERE"
  

    private var mediaRecorder: MediaRecorder? = null
    private lateinit var audioFile: File
    private var currentMode = "ARABIZI"

    private lateinit var btnSpeak: Button
    private lateinit var btnModeArabizi: Button
    private lateinit var btnModeFR: Button
    private lateinit var btnModeAR: Button
    private lateinit var btnModePro: Button

    override fun onCreateInputView(): View {
        val view = layoutInflater.inflate(R.layout.keyboard_layout, null)

        btnSpeak = view.findViewById(R.id.btnSpeak)
        btnModeArabizi = view.findViewById(R.id.btnModeArabizi)
        btnModeFR = view.findViewById(R.id.btnModeFR)
        btnModeAR = view.findViewById(R.id.btnModeAR)
        btnModePro = view.findViewById(R.id.btnModePro)

        audioFile = File(cacheDir, "voice_input.m4a")

        btnModeArabizi.setOnClickListener { selectMode("ARABIZI", btnModeArabizi) }
        btnModeFR.setOnClickListener { selectMode("FR", btnModeFR) }
        btnModeAR.setOnClickListener { selectMode("AR", btnModeAR) }
        btnModePro.setOnClickListener { selectMode("PRO", btnModePro) }

        view.findViewById<Button>(R.id.btnSwitchKeyboard).setOnClickListener {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }

        view.findViewById<Button>(R.id.btnBackspace).setOnClickListener {
            currentInputConnection?.deleteSurroundingText(1, 0)
        }

        btnSpeak.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startRecording()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    stopRecordingAndProcess()
                    true
                }
                else -> false
            }
        }

        return view
    }

    private fun selectMode(mode: String, activeButton: Button) {
        currentMode = mode
        listOf(btnModeArabizi, btnModeFR, btnModeAR, btnModePro).forEach {
            it.background.setTint(0xFF333333.toInt())
        }
        activeButton.background.setTint(0xFF25D366.toInt())
    }

    private fun startRecording() {
        btnSpeak.text = "🔴 كنسمعك... (طلق ملي تسالي)"
        btnSpeak.background.setTint(0xFFE53935.toInt())

        mediaRecorder = MediaRecorder().apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setOutputFile(audioFile.absolutePath)
            prepare()
            start()
        }
    }

    private fun stopRecordingAndProcess() {
        try {
            mediaRecorder?.stop()
            mediaRecorder?.release()
            mediaRecorder = null
        } catch (e: Exception) {
            e.printStackTrace()
        }

        btnSpeak.text = "⏳ كنصاوب النص..."
        btnSpeak.background.setTint(0xFFFFA000.toInt())

        CoroutineScope(Dispatchers.IO).launch {
            val resultText = sendAudioToGemini(audioFile)
            withContext(Dispatchers.Main) {
                if (resultText.isNotEmpty()) {
                    currentInputConnection?.commitText(resultText, 1)
                }
                btnSpeak.text = "🎙️ اضغط وتحدث (AI Speak)"
                btnSpeak.background.setTint(0xFF0084FF.toInt())
            }
        }
    }

    private fun buildSystemPrompt(): String {
        val modeInstruction = when (currentMode) {
            "ARABIZI" -> "اكتب النص بالدارجة المغربية بالحروف اللاتينية (Arabizi) مثل: w fin akhay labas 3lik، بدون أي فواصل أو نقط نهائياً."
            "FR" -> "ترجم وصيغ الكلام بالفرنسية الطبيعية (ليست حرفية)، بدون فواصل كثيرة إلا للضرورة."
            "AR" -> "صيغ الكلام بالعربية الفصحى السلسة والطبيعية، بدون فواصل كثيرة."
            "PRO" -> "صيغ الكلام على شكل رسالة أو إيميل احترافي ورسمي، مع الفواصل والنقط وتنظيم الفقرات."
            else -> ""
        }

        return """
            أنت مساعد ذكي للكتابة الفورية على الهاتف. اسمع هذا التسجيل الصوتي بالدارجة المغربية وطبّق القواعد التالية بدقة:
            1. احذف كل التمتمة (آآ، زعما، يعني، مثلا مثلا) والتردد. إذا صحح المتحدث كلامه في وسط الجملة، احتفظ بالتصحيح الأخير فقط.
            2. حوّل جميع الأرقام المنطوقة إلى أرقام (مثل 3, 5, 200 dh).
            3. أي كلمة أجنبية بالفرنسية أو الإنجليزية (مثل whatsapp, cheese, meeting, message) اكتبها بالحروف اللاتينية وليس بالعربية.
            4. $modeInstruction
            5. أرجع النص النهائي فقط جاهزاً للإرسال، بدون أي مقدمات أو شرح أو علامات تنصيص.
        """.trimIndent()
    }

    private fun sendAudioToGemini(file: File): String {
        return try {
            val audioBytes = file.readBytes()
            val base64Audio = Base64.encodeToString(audioBytes, Base64.NO_WRAP)

            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$GEMINI_API_KEY")
            val connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.setRequestProperty("Content-Type", "application/json")
            connection.doOutput = true

            val jsonBody = JSONObject().apply {
                put("contents", JSONArray().apply {
                    put(JSONObject().apply {
                        put("parts", JSONArray().apply {
                            put(JSONObject().put("text", buildSystemPrompt()))
                            put(JSONObject().apply {
                                put("inline_data", JSONObject().apply {
                                    put("mime_type", "audio/mp4")
                                    put("data", base64Audio)
                                })
                            })
                        })
                    })
                })
            }

            connection.outputStream.use { it.write(jsonBody.toString().toByteArray()) }

            val response = connection.inputStream.bufferedReader().use { it.readText() }
            val jsonResponse = JSONObject(response)
            jsonResponse.getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
                .trim()
        } catch (e: Exception) {
            e.printStackTrace()
            ""
        }
    }
}
