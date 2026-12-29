@file:Suppress("DEPRECATION")
package com.rynx.workspace

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.text.InputType
import android.util.Base64
import android.widget.Toast
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Launchpad lock: the phone's own fingerprint / PIN by default, or a separate password. */
internal object AppLock {
    const val REQUEST = 4711
    private var pending: (() -> Unit)? = null
    private var pendingFail: (() -> Unit)? = null
    /** True while the system's unlock screen is up, so that screen does not lock the Launchpad again. */
    var busy = false
        private set

    private fun prefs(c: Context) = c.getSharedPreferences("app_lock", Context.MODE_PRIVATE)
    fun reset() { busy = false }
    fun mode(c: Context) = prefs(c).getString("mode", "phone")!!

    fun phone(a: Activity, ok: () -> Unit) {
        val keyguard = a.getSystemService(KeyguardManager::class.java)
        if (!keyguard.isDeviceSecure) {
            Toast.makeText(a, "Set a screen lock on your phone to use App Lock", Toast.LENGTH_LONG).show()
            // With a password set, a phone without a screen lock must not open it.
            if (mode(a) != "password") ok()
            return
        }
        if (Build.VERSION.SDK_INT < 29) {
            pending = ok
            pendingFail = { (a as? LaunchpadActivity)?.authFailed() }
            busy = true
            a.startActivityForResult(keyguard.createConfirmDeviceCredentialIntent("Unlock Launchpad", null), REQUEST)
            return
        }
        val builder = BiometricPrompt.Builder(a).setTitle("Unlock Launchpad")
        if (Build.VERSION.SDK_INT >= 30) {
            builder.setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
        } else builder.setDeviceCredentialAllowed(true)
        busy = true
        builder.build().authenticate(CancellationSignal(), a.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { busy = false; ok() }
            override fun onAuthenticationError(code: Int, message: CharSequence) {
                busy = false
                (a as? LaunchpadActivity)?.authFailed()
            }
        })
    }

    fun result(request: Int, result: Int) {
        if (request != REQUEST) return
        busy = false
        if (result == Activity.RESULT_OK) pending?.invoke()
        else pendingFail?.invoke()
        pending = null
    }

    private fun hash(value: String, salt: ByteArray) = Base64.encodeToString(
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(value.toCharArray(), salt, 60_000, 256)).encoded, Base64.NO_WRAP)

    private fun matches(c: Context, key: String, value: String) =
        prefs(c).getString(key, null) == hash(value, Base64.decode(prefs(c).getString("salt", ""), Base64.NO_WRAP))

    private fun secret(a: Activity, hint: String) = a.field(hint).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }

    private fun toast(a: Activity, text: String) = Toast.makeText(a, text, Toast.LENGTH_SHORT).show()

    fun unlock(a: Activity, ok: () -> Unit) {
        if (mode(a) != "password") return phone(a, ok)
        val input = secret(a, "Password")
        a.modal("Unlock Launchpad", "Unlock", fields = listOf(input)) {
            if (matches(a, "pass", input.text.toString())) ok() else toast(a, "Wrong password")
        }
    }

    fun forgot(a: Activity, ok: () -> Unit) {
        val reset = { prefs(a).edit().clear().apply(); toast(a, "Now using phone lock"); ok() }
        a.sheet("Forgot password", listOf(
            Action(R.drawable.ic_finger, "Use phone fingerprint / PIN") { phone(a, reset) },
            Action(R.drawable.ic_lock, "Answer security question") {
                val input = a.field("Answer")
                a.modal(prefs(a).getString("question", "")!!, "Check", fields = listOf(input)) {
                    if (matches(a, "answer", input.text.toString().trim().lowercase())) reset() else toast(a, "Wrong answer")
                }
            }
        ))
    }

    fun settings(a: Activity) {
        a.pick("App Lock", listOf("Off", "Phone lock", "App password"),
            mapOf("off" to "Off", "phone" to "Phone lock", "password" to "App password")[mode(a)]!!) { choice ->
            // Changing the lock needs the current one.
            unlock(a) {
                if (choice != "App password") {
                    prefs(a).edit().clear().putString("mode", if (choice == "Off") "off" else "phone").apply()
                } else {
                    val pass = secret(a, "New password (4+ characters)")
                    val question = a.field("Security question")
                    val answer = a.field("Answer")
                    a.modal("App password", "Save", fields = listOf(pass, question, answer)) {
                        val q = question.text.toString().trim()
                        val r = answer.text.toString().trim().lowercase()
                        if (pass.text.length < 4 || q.isEmpty() || r.isEmpty()) toast(a, "Not saved: fill all three fields")
                        else {
                            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
                            prefs(a).edit().putString("mode", "password")
                                .putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                                .putString("pass", hash(pass.text.toString(), salt))
                                .putString("question", q).putString("answer", hash(r, salt)).apply()
                        }
                    }
                }
            }
        }
    }
}
