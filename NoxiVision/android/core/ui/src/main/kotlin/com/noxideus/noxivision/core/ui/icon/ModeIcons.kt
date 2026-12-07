package com.noxideus.noxivision.core.ui.icon

import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import com.noxideus.noxivision.core.model.VisionMode
import com.noxideus.noxivision.core.ui.R

/**
 * Mode icons: iOS stores SF Symbol names (VisionMode.swift, SettingsView.swift `iconOptions`),
 * kept as-is in the model so modes mean the same on both apps. Each is drawn here with the
 * closest Material Symbol, filled where the SF name ends in `.fill` (PARITY I1, I8).
 */
object ModeIcons {
    private val bySfName: Map<String, Int> = mapOf(
        // Built-in modes.
        "eye.fill" to R.drawable.noxi_mode_visibility,
        "wrench.and.screwdriver.fill" to R.drawable.noxi_mode_handyman,
        "thermometer.medium" to R.drawable.noxi_mode_thermostat,
        "drop.fill" to R.drawable.noxi_mode_water_drop,
        "bolt.fill" to R.drawable.noxi_mode_bolt,
        "qrcode.viewfinder" to R.drawable.noxi_mode_qr_code_scanner,
        "shippingbox.fill" to R.drawable.noxi_mode_inventory_2,
        "exclamationmark.shield.fill" to R.drawable.noxi_mode_gpp_maybe,
        "doc.text.viewfinder" to R.drawable.noxi_mode_document_scanner,
        // Custom mode choices, in grid order.
        "star.fill" to R.drawable.noxi_mode_star,
        "heart.fill" to R.drawable.noxi_mode_favorite,
        "flame.fill" to R.drawable.noxi_mode_local_fire_department,
        "leaf.fill" to R.drawable.noxi_mode_eco,
        "hammer.fill" to R.drawable.noxi_mode_hardware,
        "paintbrush.fill" to R.drawable.noxi_mode_brush,
        "wrench.fill" to R.drawable.noxi_mode_build,
        "scissors" to R.drawable.noxi_mode_content_cut,
        "cart.fill" to R.drawable.noxi_mode_shopping_cart,
        "bag.fill" to R.drawable.noxi_mode_shopping_bag,
        "creditcard.fill" to R.drawable.noxi_mode_credit_card,
        "house.fill" to R.drawable.noxi_mode_home,
        "building.2.fill" to R.drawable.noxi_mode_apartment,
        "car.fill" to R.drawable.noxi_mode_directions_car,
        "airplane" to R.drawable.noxi_mode_flight,
        "bus.fill" to R.drawable.noxi_mode_directions_bus,
        "cross.case.fill" to R.drawable.noxi_mode_medical_services,
        "stethoscope" to R.drawable.noxi_mode_stethoscope,
        "pill.fill" to R.drawable.noxi_mode_pill,
        "syringe.fill" to R.drawable.noxi_mode_vaccines,
        "book.fill" to R.drawable.noxi_mode_book,
        "graduationcap.fill" to R.drawable.noxi_mode_school,
        "pencil" to R.drawable.noxi_mode_edit,
        "ruler.fill" to R.drawable.noxi_mode_straighten,
        "music.note" to R.drawable.noxi_mode_music_note,
        "film.fill" to R.drawable.noxi_mode_movie,
        "camera.fill" to R.drawable.noxi_mode_photo_camera,
        "photo.fill" to R.drawable.noxi_mode_image,
        "gamecontroller.fill" to R.drawable.noxi_mode_sports_esports,
        "sportscourt.fill" to R.drawable.noxi_mode_stadium,
        "figure.walk" to R.drawable.noxi_mode_directions_walk,
        "dumbbell.fill" to R.drawable.noxi_mode_fitness_center,
        "cup.and.saucer.fill" to R.drawable.noxi_mode_local_cafe,
        "fork.knife" to R.drawable.noxi_mode_restaurant,
        "wineglass.fill" to R.drawable.noxi_mode_wine_bar,
        "birthday.cake.fill" to R.drawable.noxi_mode_cake,
        "pawprint.fill" to R.drawable.noxi_mode_pets,
        "globe" to R.drawable.noxi_mode_public,
        "map.fill" to R.drawable.noxi_mode_map,
        "location.fill" to R.drawable.noxi_mode_near_me,
        "magnifyingglass" to R.drawable.noxi_mode_search,
        "lightbulb.fill" to R.drawable.noxi_mode_lightbulb,
        "antenna.radiowaves.left.and.right" to R.drawable.noxi_mode_cell_tower,
        "wifi" to R.drawable.noxi_mode_wifi,
        "lock.fill" to R.drawable.noxi_mode_lock,
        "key.fill" to R.drawable.noxi_mode_key,
        "shield.fill" to R.drawable.noxi_mode_shield,
        "checkmark.seal.fill" to R.drawable.noxi_mode_verified,
        "chart.bar.fill" to R.drawable.noxi_mode_bar_chart,
        "chart.pie.fill" to R.drawable.noxi_mode_pie_chart,
        "function" to R.drawable.noxi_mode_function,
        "number" to R.drawable.noxi_mode_tag,
    )

    /** Every SF name with its own drawable, for the tests. */
    val knownNames: Set<String> get() = bySfName.keys

    /** The drawable for an SF Symbol name; a star for a name this app does not know. */
    @DrawableRes
    fun drawable(sfName: String): Int = bySfName[sfName] ?: R.drawable.noxi_mode_star
}

@get:DrawableRes
val VisionMode.iconRes: Int get() = ModeIcons.drawable(icon)

/** `#RRGGBB` as stored by iOS; orange when it cannot be read (iOS `hexToColor`: the system orange). */
fun modeColor(hex: String): Color {
    val digits = hex.removePrefix("#")
    val rgb = digits.takeIf { it.length == 6 }?.toLongOrNull(16) ?: return FALLBACK
    return Color(0xFF000000 or rgb)
}

val VisionMode.uiColor: Color get() = modeColor(color)

private val FALLBACK = Color(0xFFE87B35)
