package ai.mahi.assistant

import android.content.Context

/**
 * Metadata and nominal normalized (0..1) face landmarks for each selectable anime character.
 *
 * All coordinates are fractions of the bitmap's width / height, used as tight starting anchors
 * for the runtime auto-calibrator in [AnimeCharacter] (which samples each artwork's real skin
 * tones and snaps eyes & mouth onto the painted features for crisp lip-sync and blinking).
 */
data class CharacterProfile(
    val id: String,
    val name: String,
    val subtitle: String,
    val resName: String,
    val isDefault: Boolean = false,
    val hasBgMask: Boolean = false,
    // Nominal eye & mouth anchors (0..1 of image width / height)
    val eyeLX: Float,
    val eyeLY: Float,
    val eyeRX: Float,
    val eyeRY: Float,
    val mouthX: Float,
    val mouthY: Float,
    // Approximate hair colour RGB for hair-sway mesh weights (ignored when isDefault = true)
    val hairR: Int = 245,
    val hairG: Int = 160,
    val hairB: Int = 190
)

object CharacterCatalog {
    const val DEFAULT_ID = "mahi"

    val ALL: List<CharacterProfile> = listOf(
        CharacterProfile(
            id = "mahi",
            name = "Mahi",
            subtitle = "Classic Pink",
            resName = "yasmin_character",
            isDefault = true,
            hasBgMask = true,
            eyeLX = 351f / 768f, eyeLY = 260f / 1376f,
            eyeRX = 420f / 768f, eyeRY = 251f / 1376f,
            mouthX = 390f / 768f, mouthY = 298f / 1376f,
            hairR = 245, hairG = 165, hairB = 195
        ),
        CharacterProfile(
            id = "golden_cat",
            name = "Golden Cat",
            subtitle = "Blonde Lolita",
            resName = "char_golden_cat",
            eyeLX = 0.434f, eyeLY = 0.148f,
            eyeRX = 0.504f, eyeRY = 0.145f,
            mouthX = 0.471f, mouthY = 0.181f,
            hairR = 245, hairG = 220, hairB = 158
        ),
        CharacterProfile(
            id = "aqua_deer",
            name = "Aqua Deer",
            subtitle = "Teal Street",
            resName = "char_aqua_deer",
            eyeLX = 0.443f, eyeLY = 0.178f,
            eyeRX = 0.511f, eyeRY = 0.163f,
            mouthX = 0.486f, mouthY = 0.201f,
            hairR = 115, hairG = 200, hairB = 192
        ),
        CharacterProfile(
            id = "clockwork_bear",
            name = "Clockwork",
            subtitle = "Steampunk Bear",
            resName = "char_clockwork_bear",
            eyeLX = 0.453f, eyeLY = 0.140f,
            eyeRX = 0.517f, eyeRY = 0.138f,
            mouthX = 0.486f, mouthY = 0.170f,
            hairR = 158, hairG = 112, hairB = 82
        ),
        CharacterProfile(
            id = "tiger",
            name = "Tiger",
            subtitle = "Amber Hoodie",
            resName = "char_tiger",
            eyeLX = 0.437f, eyeLY = 0.158f,
            eyeRX = 0.501f, eyeRY = 0.146f,
            mouthX = 0.477f, mouthY = 0.183f,
            hairR = 250, hairG = 158, hairB = 72
        ),
        CharacterProfile(
            id = "mint_bear",
            name = "Mint Bear",
            subtitle = "Pastel Hoodie",
            resName = "char_mint_bear",
            eyeLX = 0.440f, eyeLY = 0.166f,
            eyeRX = 0.506f, eyeRY = 0.155f,
            mouthX = 0.481f, mouthY = 0.193f,
            hairR = 175, hairG = 232, hairB = 204
        ),
        CharacterProfile(
            id = "starlight_bunny",
            name = "Starlight",
            subtitle = "Cosmic Bunny",
            resName = "char_starlight_bunny",
            eyeLX = 0.437f, eyeLY = 0.179f,
            eyeRX = 0.506f, eyeRY = 0.167f,
            mouthX = 0.479f, mouthY = 0.208f,
            hairR = 76, hairG = 98, hairB = 186
        ),
        CharacterProfile(
            id = "cloud_sheep",
            name = "Cloud Sheep",
            subtitle = "Lavender Lace",
            resName = "char_cloud_sheep",
            eyeLX = 0.448f, eyeLY = 0.142f,
            eyeRX = 0.515f, eyeRY = 0.133f,
            mouthX = 0.489f, mouthY = 0.172f,
            hairR = 208, hairG = 190, hairB = 235
        ),
        CharacterProfile(
            id = "crystal_fox",
            name = "Crystal Fox",
            subtitle = "Violet Fox",
            resName = "char_crystal_fox",
            eyeLX = 0.446f, eyeLY = 0.162f,
            eyeRX = 0.513f, eyeRY = 0.155f,
            mouthX = 0.484f, mouthY = 0.191f,
            hairR = 166, hairG = 128, hairB = 224
        ),
        CharacterProfile(
            id = "sakura_kimono",
            name = "Sakura",
            subtitle = "Kimono Cat",
            resName = "char_sakura_kimono",
            eyeLX = 0.483f, eyeLY = 0.156f,
            eyeRX = 0.531f, eyeRY = 0.153f,
            mouthX = 0.509f, mouthY = 0.193f,
            hairR = 246, hairG = 178, hairB = 200
        ),
        CharacterProfile(
            id = "panda",
            name = "Panda",
            subtitle = "Silver Hoodie",
            resName = "char_panda",
            eyeLX = 0.438f, eyeLY = 0.165f,
            eyeRX = 0.501f, eyeRY = 0.148f,
            mouthX = 0.478f, mouthY = 0.189f,
            hairR = 214, hairG = 216, hairB = 232
        )
    )

    val DEFAULT: CharacterProfile get() = ALL.first()

    fun find(id: String): CharacterProfile = ALL.firstOrNull { it.id == id } ?: DEFAULT

    fun savedId(ctx: Context): String = find(Prefs.get(ctx, Prefs.CHARACTER, DEFAULT_ID)).id

    fun select(ctx: Context, id: String): CharacterProfile {
        val chosen = find(id)
        Prefs.put(ctx, Prefs.CHARACTER, chosen.id)
        AppState.characterId.value = chosen.id
        return chosen
    }

    fun resIdOf(ctx: Context, profile: CharacterProfile): Int =
        ctx.resources.getIdentifier(profile.resName, "drawable", ctx.packageName)
}
