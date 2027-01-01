package ai.mahi.assistant

import android.app.Application

/** Application class. Its only job is to give the custom lock a place to start in every process start (also when Android starts a service at boot). */
class YasminApp : Application() {
    override fun onCreate() {
        super.onCreate()
        try { Prefs.migrateDefaults(this) } catch (_: Throwable) {}   // v2.33: Gemini 3.1 Flash Live + Leda voice become the active choice once
        try { AppState.characterId.value = CharacterCatalog.savedId(this) } catch (_: Throwable) {}
        try { ReplySettings.init(this) } catch (_: Throwable) {}
        try { YasminLockManager.init(this) } catch (_: Throwable) {}
        try { EdgeGlow.init(this) } catch (_: Throwable) {}   // v2.38: the glow around the screen edge while Yasmin is on
    }
}
