package com.ravi.lenspulse.sample

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.ravi.lenspulse.LensPulse
import okhttp3.Request
import java.io.IOException

/** Playground: every button exercises one LensPulse tracker. */
class MainActivity : AppCompatActivity() {
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        status = findViewById(R.id.status)
        setupButtons()
        loadFeed()
    }

    private fun setupButtons() {
        findViewById<android.view.View>(R.id.btn_cart).setOnClickListener { onCartClicked() }
        findViewById<android.view.View>(R.id.btn_checkout).setOnClickListener { onCheckoutClicked() }
        findViewById<android.view.View>(R.id.btn_logs).setOnClickListener { writeLogs() }
        findViewById<android.view.View>(R.id.btn_network).setOnClickListener { callApi() }
        findViewById<android.view.View>(R.id.btn_slow).setOnClickListener { recalculatePrices() }
        findViewById<android.view.View>(R.id.btn_anr).setOnClickListener { freezeMainThread() }
        findViewById<android.view.View>(R.id.btn_crash).setOnClickListener { crash() }
        findViewById<android.view.View>(R.id.btn_open).setOnClickListener { LensPulse.open(this) }
    }

    private fun loadFeed() {
        Thread({
            fetch("https://httpbin.org/json")
        }, "feed-loader").start()
    }

    private fun onCartClicked() {
        val count = CartRepository.add("SKU-42")
        LensPulse.event("add_to_cart", mapOf("sku" to "SKU-42", "count" to count))
        status.text = "Cart: $count item(s)"
    }

    private fun onCheckoutClicked() {
        LensPulse.stage("checkout_started")
        startActivity(Intent(this, CheckoutActivity::class.java))
    }

    private fun writeLogs() {
        Log.v(TAG, "verbose: cache hit ratio 0.93")
        Log.d(TAG, "debug: user tapped logs")
        Log.i(TAG, "info: 3 items in feed")
        Log.w(TAG, "warn: image decode slow (212ms)")
        Log.e(TAG, "error: failed to parse promo banner", IllegalArgumentException("Unexpected token '<' at 0"))
    }

    private fun callApi() {
        Thread({
            fetch("https://httpbin.org/get?page=1")
            fetch("https://httpbin.org/status/404")
            fetch("https://httpbin.org/delay/1")
        }, "api-worker").start()
    }

    private fun fetch(url: String) {
        try {
            SampleApp.http.newCall(Request.Builder().url(url).header("Authorization", "Bearer secret").build())
                .execute().use { r -> Log.d(TAG, "GET $url -> ${r.code}") }
        } catch (e: IOException) {
            Log.w(TAG, "GET $url failed: ${e.message}")
        }
    }

    private fun recalculatePrices() {
        var total = 0.0
        repeat(5) { total += PriceCalculator.priceFor(it) }
        status.text = "Total: %.2f".format(total)
    }

    private fun freezeMainThread() {
        Log.w(TAG, "about to block the main thread for 6s")
        Thread.sleep(6_000)
    }

    private fun crash() {
        CheckoutValidator.validate(null)
    }

    private companion object {
        const val TAG = "Main"
    }
}

object CartRepository {
    private val items = mutableListOf<String>()

    fun add(sku: String): Int {
        items.add(sku)
        persist()
        return items.size
    }

    private fun persist() {
        Thread.sleep(4)
    }
}

object PriceCalculator {
    fun priceFor(i: Int): Double {
        Thread.sleep(36) // deliberately slow: shows red in Insights → "Slowest on main thread"
        return 9.99 * (i + 1)
    }
}

object CheckoutValidator {
    fun validate(address: String?) {
        requireNotNull(address) { "Shipping address is missing" }
    }
}
