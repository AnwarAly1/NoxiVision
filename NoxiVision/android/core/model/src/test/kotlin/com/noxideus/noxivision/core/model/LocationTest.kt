package com.noxideus.noxivision.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LocationTest {

    @Test
    fun `a reply without a tag is left as it is`() {
        val reply = "Certainly, sir. The café is on your left [behind the bus stop]."
        assertThat(Directions.parse(reply)).isEqualTo(Directions.Parsed(reply, null))
    }

    @Test
    fun `the tag gives the trip and leaves the reply`() {
        val parsed = Directions.parse("Very good, sir. Google Maps will take you to the Hassan II Mosque. [navigate: Hassan II Mosque, Casablanca]")
        assertThat(parsed.trip).isEqualTo(Trip("Hassan II Mosque, Casablanca", TravelMode.DRIVING))
        assertThat(parsed.text).isEqualTo("Very good, sir. Google Maps will take you to the Hassan II Mosque.")
    }

    @Test
    fun `walking, cycling, quotes, code marks and a tag mid-sentence`() {
        assertThat(Directions.parse("On foot, sir [navigate walking: \"Jardin Majorelle, Marrakesh\"].").trip)
            .isEqualTo(Trip("Jardin Majorelle, Marrakesh", TravelMode.WALKING))
        assertThat(Directions.parse("On foot, sir [navigate walking: \"Jardin Majorelle, Marrakesh\"].").text).isEqualTo("On foot, sir.")
        assertThat(Directions.parse("`[Navigate Cycling: Ain Diab]`").trip).isEqualTo(Trip("Ain Diab", TravelMode.CYCLING))
        assertThat(Directions.parse("`[Navigate Cycling: Ain Diab]`").text).isEmpty()
        assertThat(Directions.parse("Right away [ navigate :  petrol station ] sir").text).isEqualTo("Right away sir")
    }

    @Test
    fun `the last tag wins, and an empty one is no trip`() {
        val parsed = Directions.parse("Line one [navigate: Rabat]\nLine two [navigate: Tangier Med port]")
        assertThat(parsed.trip).isEqualTo(Trip("Tangier Med port"))
        assertThat(parsed.text).isEqualTo("Line one\nLine two")
        assertThat(Directions.parse("Hmm [navigate: \"\"]").trip).isNull()
        assertThat(Directions.parse("Hmm [navigate: \"\"]").text).isEqualTo("Hmm")
    }

    @Test
    fun `the location line has the address, the coordinates and the movement`() {
        val here = Whereabouts(
            latitude = 33.573109,
            longitude = -7.589843,
            accuracyM = 12.4f,
            speedMps = 13.4f,
            bearingDeg = 50f,
            address = "Boulevard d'Anfa, Casablanca 20250, Morocco",
        )
        assertThat(here.wireLine()).isEqualTo(
            "[User's location: Boulevard d'Anfa, Casablanca 20250, Morocco (33.57311, -7.58984, ±12 m), moving at 48 km/h heading north-east]",
        )
    }

    @Test
    fun `without an address, standing still, approximate and old`() {
        val here = Whereabouts(latitude = 34.02, longitude = -6.83, accuracyM = 2_400f, speedMps = 0.4f, ageMs = 5 * 60_000L)
        assertThat(here.wireLine()).isEqualTo("[User's location: 34.02000, -6.83000, ±2 km, 5 min ago]")
        assertThat(Whereabouts(1.0, 2.0).wireLine()).isEqualTo("[User's location: 1.00000, 2.00000]")
    }

    @Test
    fun `compass points`() {
        assertThat(Whereabouts.compassPoint(0f)).isEqualTo("north")
        assertThat(Whereabouts.compassPoint(359f)).isEqualTo("north")
        assertThat(Whereabouts.compassPoint(90f)).isEqualTo("east")
        assertThat(Whereabouts.compassPoint(200f)).isEqualTo("south")
        assertThat(Whereabouts.compassPoint(-90f)).isEqualTo("west")
        assertThat(Whereabouts.compassPoint(315f)).isEqualTo("north-west")
    }

    @Test
    fun `context lines go under the prompt, before the user's words`() {
        val mode = BuiltInModes.General.copy(systemPrompt = "Prompt.")
        assertThat(mode.wireText("hi", manner = null, context = listOf("[A]", "[B]")))
            .isEqualTo("[Mode: General] Prompt.\n[A]\n[B]\n\nUser: hi")
    }
}
