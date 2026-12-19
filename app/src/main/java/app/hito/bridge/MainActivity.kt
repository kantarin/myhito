package app.hito.bridge

import android.app.Activity
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.os.Bundle
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.gms.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.android.gms.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import java.nio.charset.StandardCharsets

class MainActivity : Activity() {
    private lateinit var addressInput: EditText
    private lateinit var transactionInput: EditText
    private lateinit var resultText: TextView
    private lateinit var nfcStatus: TextView
    private var nfcAdapter: NfcAdapter? = null
    private var pendingIntent: PendingIntent? = null
    private var awaitingTag = false
    private var activityResumed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        nfcAdapter = NfcAdapter.getDefaultAdapter(this)
        val dispatchIntent = Intent(this, javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        pendingIntent = PendingIntent.getActivity(
            this,
            0,
            dispatchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        buildScreen()
        if (intent?.action == NfcAdapter.ACTION_TAG_DISCOVERED || intent?.action == NfcAdapter.ACTION_TECH_DISCOVERED || intent?.action == NfcAdapter.ACTION_NDEF_DISCOVERED) {
            handleNfcIntent(intent)
        }
    }

    private fun buildScreen() {
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(20))
            setBackgroundColor(0xFFF7F7F9.toInt())
        }
        val scroller = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroller.addView(content)
        outer.addView(scroller, LinearLayout.LayoutParams(-1, 0, 1f))

        content.addView(label("Hito Bridge", 28, true))
        content.addView(label("ต้นแบบ Android · ส่งคำขอ Ethereum ไปยัง Hito ผ่าน NFC และรับผลเซ็นผ่าน QR", 15, false), spaced())
        content.addView(label("1 · เตรียมคำขอ", 19, true), spaced(18))

        addressInput = EditText(this).apply {
            hint = "ที่อยู่ Ethereum ของ Hito (0x… )"
            singleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setTextColor(0xFF15151A.toInt())
            setHintTextColor(0xFF73737D.toInt())
        }
        content.addView(addressInput, spaced())

        transactionInput = EditText(this).apply {
            hint = "Unsigned transaction hex (0x…)"
            minLines = 3
            maxLines = 8
            gravity = Gravity.TOP
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setTextColor(0xFF15151A.toInt())
            setHintTextColor(0xFF73737D.toInt())
        }
        content.addView(transactionInput, spaced())

        val sendButton = Button(this).apply {
            text = "ส่งไปยัง Hito ผ่าน NFC"
            setOnClickListener { startNfcSend() }
        }
        content.addView(sendButton, spaced())
        nfcStatus = label("ปลดล็อก Hito แล้วเปิดเมนู SEND ก่อนกดส่ง", 14, false)
        content.addView(nfcStatus, spaced())

        content.addView(label("2 · รับผลการเซ็น", 19, true), spaced(22))
        content.addView(Button(this).apply {
            text = "สแกน QR จาก Hito"
            setOnClickListener { scanSignedQr() }
        }, spaced())
        resultText = label("ยังไม่มี signed transaction", 13, false).apply {
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        content.addView(resultText, spaced())
        content.addView(Button(this).apply {
            text = "คัดลอกผลลัพธ์"
            setOnClickListener { copyResult() }
        }, spaced())

        content.addView(label("ความปลอดภัย", 17, true), spaced(24))
        content.addView(label("แอปนี้ไม่ขอหรือเก็บ seed phrase/private key และไม่ส่งธุรกรรมขึ้นเครือข่าย แต่ยังเป็นต้นแบบที่ไม่ผ่านการตรวจสอบความปลอดภัย กรุณาทดสอบ testnet เท่านั้น และตรวจเครือข่าย ที่อยู่ จำนวนเงิน และรายละเอียดทั้งหมดบนหน้าจอ Hito ก่อนยืนยัน ห้ามใช้กับเงินจริง", 14, false))
        setContentView(outer)
    }

    private fun startNfcSend() {
        val address = addressInput.text.toString().trim()
        val tx = transactionInput.text.toString().trim()
        if (!address.matches(Regex("0x[0-9a-fA-F]{40}"))) {
            toast("กรุณากรอก Ethereum address ให้ครบ 0x และ 40 ตัวอักษรฐานสิบหก")
            return
        }
        if (!tx.matches(Regex("0x[0-9a-fA-F]+"))) {
            toast("กรุณากรอก unsigned transaction เป็น hex ที่ขึ้นต้นด้วย 0x")
            return
        }
        val adapter = nfcAdapter
        if (adapter == null) {
            toast("โทรศัพท์รุ่นนี้ไม่มี NFC")
            return
        }
        if (!adapter.isEnabled) {
            toast("กรุณาเปิด NFC ในการตั้งค่า Android แล้วลองอีกครั้ง")
            return
        }
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(transactionInput.windowToken, 0)
        awaitingTag = true
        nfcStatus.text = "กำลังรอแตะ NFC — ปลดล็อก Hito แล้วเปิด SEND"
        updateForegroundDispatch()
        toast("แตะด้านหลังโทรศัพท์บริเวณ NFC ของ Hito")
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        updateForegroundDispatch()
    }

    override fun onPause() {
        activityResumed = false
        try {
            nfcAdapter?.disableForegroundDispatch(this)
        } catch (_: IllegalStateException) {
            // Activity was not in the foreground-dispatch state.
        }
        super.onPause()
    }

    private fun updateForegroundDispatch() {
        if (!activityResumed || !awaitingTag) return
        val adapter = nfcAdapter ?: return
        val dispatchPendingIntent = pendingIntent ?: return
        try {
            adapter.enableForegroundDispatch(this, dispatchPendingIntent, null, null)
        } catch (error: IllegalStateException) {
            nfcStatus.text = "เปิด NFC foreground dispatch ไม่สำเร็จ: ${error.localizedMessage}"
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNfcIntent(intent)
    }

    private fun handleNfcIntent(intent: Intent?) {
        if (!awaitingTag || intent == null) return
        @Suppress("DEPRECATION")
        val tag = intent.getParcelableExtra(NfcAdapter.EXTRA_TAG) as? Tag
        if (tag == null) {
            nfcStatus.text = "ไม่พบแท็ก NFC ที่ใช้ได้ ลองแตะอีกครั้ง"
            return
        }
        awaitingTag = false
        try {
            writeHitoRequest(tag)
            nfcStatus.text = "ส่งคำขอแล้ว — ตรวจรายละเอียดและยืนยันบนหน้าจอ Hito เท่านั้น"
            toast("ส่งคำขอไปยัง Hito แล้ว")
        } catch (error: Exception) {
            nfcStatus.text = "ส่ง NFC ไม่สำเร็จ: ${error.localizedMessage ?: "โปรดลองใหม่"}"
            toast("ส่ง NFC ไม่สำเร็จ")
        }
    }

    private fun writeHitoRequest(tag: Tag) {
        val address = addressInput.text.toString().trim()
        val tx = transactionInput.text.toString().trim()
        val request = "eth.send:$address:$tx"
        val ndef = Ndef.get(tag) ?: throw IllegalStateException("Hito ไม่ได้แสดงแท็ก NDEF ที่เขียนได้")
        ndef.connect()
        try {
            if (!ndef.isWritable) throw IllegalStateException("แท็ก NDEF ของ Hito เป็นแบบอ่านอย่างเดียว")
            // Matches Hito Link's documented NFC text-record payload (raw UTF-8 request bytes).
            val record = NdefRecord(
                NdefRecord.TNF_WELL_KNOWN,
                NdefRecord.RTD_TEXT,
                ByteArray(0),
                request.toByteArray(StandardCharsets.UTF_8)
            )
            val message = NdefMessage(arrayOf(record))
            if (message.toByteArray().size > ndef.maxSize) throw IllegalStateException("คำขอใหญ่เกินความจุ NDEF ของ Hito")
            ndef.writeNdefMessage(message)
        } finally {
            try { ndef.close() } catch (_: Exception) { }
        }
    }

    private fun scanSignedQr() {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
        GmsBarcodeScanning.getClient(this, options).startScan()
            .addOnSuccessListener { barcode ->
                val value = barcode.rawValue?.trim().orEmpty()
                if (value.matches(Regex("0x[0-9a-fA-F]+"))) {
                    resultText.text = value
                } else {
                    toast("QR นี้ไม่ใช่ signed transaction แบบ 0x hex ที่แอปรู้จัก")
                }
            }
            .addOnCanceledListener { }
            .addOnFailureListener { error -> toast("สแกน QR ไม่สำเร็จ: ${error.localizedMessage}") }
    }

    private fun copyResult() {
        val result = resultText.text.toString()
        if (!result.startsWith("0x")) {
            toast("ยังไม่มีผลลัพธ์ให้คัดลอก")
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Hito signed transaction", result))
        toast("คัดลอกแล้ว")
    }

    private fun label(text: String, size: Int, bold: Boolean): TextView = TextView(this).apply {
        this.text = text
        textSize = size.toFloat()
        setTextColor(if (bold) 0xFF17171C.toInt() else 0xFF55555F.toInt())
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun spaced(top: Int = 8): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(top)
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
