package com.noxideus.visionclaude.core.network

import com.google.common.truth.Truth.assertThat
import com.noxideus.visionclaude.core.model.Clock
import org.junit.Test

class MessageIdFactoryTest {

    @Test
    fun `ids are android-millis-counter and stay unique within one millisecond`() {
        var now = 1_764_859_200_000L
        val ids = MessageIdFactory(Clock { now })

        assertThat(ids.next()).isEqualTo("android-1764859200000-1")
        assertThat(ids.next()).isEqualTo("android-1764859200000-2")
        now += 5
        assertThat(ids.next()).isEqualTo("android-1764859200005-3")
    }
}
