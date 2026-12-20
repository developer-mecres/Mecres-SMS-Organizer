package com.mecres.core.designsystem

import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Tokens copied from the approved mockup (proto/index.html .dark/.light/.comfortable/.compact). */
class TokensTest {
    @Test fun midnightPlumDark() {
        assertThat(MecresColors.Dark.background).isEqualTo(Color(0xFF0F0B16))
        assertThat(MecresColors.Dark.surface).isEqualTo(Color(0xFF1B1526))
        assertThat(MecresColors.Dark.primary).isEqualTo(Color(0xFFB79CFF))
        assertThat(MecresColors.Dark.danger).isEqualTo(Color(0xFFFF8A80))
        assertThat(MecresColors.Dark.unreadDot).isEqualTo(Color(0xFFF28B82))
    }

    @Test fun lavenderDayLight() {
        assertThat(MecresColors.Light.background).isEqualTo(Color(0xFFFBF8FF))
        assertThat(MecresColors.Light.surface).isEqualTo(Color(0xFFFFFFFF))
        assertThat(MecresColors.Light.primary).isEqualTo(Color(0xFF5B2DB8))
        assertThat(MecresColors.Light.danger).isEqualTo(Color(0xFFB3261E))
    }

    @Test fun densities() {
        assertThat(MecresDensity.Comfortable.chipHeight.value).isEqualTo(40f)
        assertThat(MecresDensity.Compact.chipHeight.value).isEqualTo(32f)
        assertThat(MecresDensity.Comfortable.titleSize.value).isEqualTo(34f)
        assertThat(MecresDensity.Compact.titleSize.value).isEqualTo(26f)
        assertThat(MecresDensity.Comfortable.navHeight.value).isEqualTo(80f)
        assertThat(MecresDensity.Compact.navHeight.value).isEqualTo(64f)
    }

    @Test fun touchTargetsAreAtLeast48dpInBothDensities() {
        // The mockup's compact --tap is 44px; Android accessibility checks need 48dp. Kept at 48dp (docs/decisions.md D-006).
        assertThat(MecresDensity.Comfortable.minTouchTarget.value).isAtLeast(48f)
        assertThat(MecresDensity.Compact.minTouchTarget.value).isAtLeast(48f)
    }
}
