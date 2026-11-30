package com.ravi.lenspulse.sample

import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.ravi.lenspulse.LensPulse

/** Activity hosting fragments, to show fragment screens and lifecycle in LensPulse. */
class CheckoutActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(FrameLayout(this).apply { id = R.id.checkout_container })
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction().replace(R.id.checkout_container, AddressFragment()).commit()
        }
    }
}

class AddressFragment : Fragment() {
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View =
        page("Shipping address", "Continue to payment", R.id.btn_continue) { continueToPayment() }

    private fun continueToPayment() {
        Log.i("Checkout", "address confirmed")
        parentFragmentManager.beginTransaction()
            .replace(R.id.checkout_container, PaymentFragment())
            .addToBackStack(null)
            .commit()
    }
}

class PaymentFragment : Fragment() {
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View =
        page("Payment", "Pay now", R.id.btn_pay) { pay() }

    private fun pay() {
        LensPulse.stage("payment_submitted")
        Log.i("Checkout", "payment submitted")
        requireActivity().finish()
    }
}

private fun Fragment.page(title: String, action: String, buttonId: Int, onClick: () -> Unit): View =
    LinearLayout(requireContext()).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        addView(TextView(context).apply { text = title; textSize = 22f })
        addView(Button(context).apply {
            id = buttonId
            text = action
            setOnClickListener { onClick() }
        })
    }
