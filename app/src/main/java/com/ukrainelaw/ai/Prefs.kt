package com.ukrainelaw.ai

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Settings stored encrypted on the device. API keys never leave it except to the chosen provider. */
class Prefs(context: Context) {
    private val sp: SharedPreferences = EncryptedSharedPreferences.create(
        context, "secure_prefs",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )
    var providerId: String
        get() = sp.getString("provider", "anthropic").orEmpty()
        set(v) { sp.edit().putString("provider", v).apply() }
    var customUrl: String
        get() = sp.getString("custom_url", "").orEmpty()
        set(v) { sp.edit().putString("custom_url", v.trim()).apply() }
    fun key(id: String): String = sp.getString("key_$id", "").orEmpty()
    fun setKey(id: String, v: String) { sp.edit().putString("key_$id", v.trim()).apply() }
    fun model(id: String): String = sp.getString("model_$id", "").orEmpty()
    fun setModel(id: String, v: String) { sp.edit().putString("model_$id", v.trim()).apply() }
    var speak: Boolean
        get() = sp.getBoolean("speak", true)
        set(v) { sp.edit().putBoolean("speak", v).apply() }
}