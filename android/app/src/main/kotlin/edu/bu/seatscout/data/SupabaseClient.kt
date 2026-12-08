package edu.bu.seatscout.data

import android.content.Context
import com.russhwolf.settings.SharedPreferencesSettings
import edu.bu.seatscout.BuildConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.FlowType
import io.github.jan.supabase.auth.SettingsCodeVerifierCache
import io.github.jan.supabase.auth.SettingsSessionManager
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest

internal object SupabaseProvider {
    val client: SupabaseClient by lazy { createClient() }
    val publicComments: SupabaseClient by lazy { createClient(withAuth = false) }

    private var commentClient: SupabaseClient? = null

    @Synchronized
    fun forComments(context: Context): SupabaseClient = commentClient ?: createClient(
        SharedPreferencesSettings(
            context.getSharedPreferences("seat-scout-comments-auth", Context.MODE_PRIVATE)
        )
    ).also { commentClient = it }

    private fun createClient(
        commentSettings: SharedPreferencesSettings? = null,
        withAuth: Boolean = true
    ): SupabaseClient {
        check(BuildConfig.SUPABASE_URL.isNotBlank() &&
            BuildConfig.SUPABASE_PUBLISHABLE_KEY.isNotBlank()) {
            "Set SUPABASE_URL and SUPABASE_PUBLISHABLE_KEY in the Android project's local.properties."
        }
        return createSupabaseClient(
            supabaseUrl = BuildConfig.SUPABASE_URL,
            supabaseKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY
        ) {
            if (withAuth) install(Auth) {
                if (commentSettings != null) {
                    flowType = FlowType.PKCE
                    sessionManager = SettingsSessionManager(settings = commentSettings)
                    codeVerifierCache = SettingsCodeVerifierCache(settings = commentSettings)
                }
            }
            install(Postgrest)
        }
    }
}
