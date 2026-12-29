package com.mecres.smsorganizer.finance

import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import com.mecres.smsorganizer.model.CategoryOrigin
import org.junit.Test

class SpendOriginTest {
    private fun txn(merchant: String? = "Cafe Noir", upi: String? = null, categoryId: Long? = null, direction: Direction = Direction.OUT) =
        Txn(1, 1, 1_000, Money(50000, "INR"), direction, merchant, upiId = upi, categoryId = categoryId)

    @Test fun aCategoryTheCommunityGaveIsMarkedAsFromTheCommunity() {
        val shared = mapOf("cafe noir" to SpendCategory.FOOD.id)
        assertThat(SpendOrigin.of(txn(), emptyMap(), shared, emptySet())).isEqualTo(CategoryOrigin.COMMUNITY)
        assertThat(SpendOrigin.of(txn(merchant = null, upi = "cafe.rzp@axis"), emptyMap(), mapOf("cafe.rzp@axis" to 1L), emptySet())).isEqualTo(CategoryOrigin.COMMUNITY)
    }

    @Test fun theUsersOwnChoiceWinsAndIsMarkedSharedOnlyWhenShared() {
        val shared = mapOf("cafe noir" to SpendCategory.FOOD.id)
        val mine = mapOf("cafe noir" to SpendCategory.SHOPPING.id)
        assertThat(SpendOrigin.of(txn(), mine, shared, emptySet())).isEqualTo(CategoryOrigin.NONE)
        assertThat(SpendOrigin.of(txn(), mine, shared, setOf("cafe noir"))).isEqualTo(CategoryOrigin.SHARED)
        // A choice for one payment, stored on the row, is the user's own too.
        assertThat(SpendOrigin.of(txn(categoryId = SpendCategory.HEALTH.id), emptyMap(), shared, emptySet())).isEqualTo(CategoryOrigin.NONE)
    }

    @Test fun rulesAndMoneyInHaveNoMark() {
        assertThat(SpendOrigin.of(txn(merchant = "Swiggy"), emptyMap(), emptyMap(), emptySet())).isEqualTo(CategoryOrigin.NONE)
        assertThat(SpendOrigin.of(txn(direction = Direction.IN), emptyMap(), mapOf("cafe noir" to 1L), emptySet())).isEqualTo(CategoryOrigin.NONE)
    }

    @Test fun namesMatchRegardlessOfCaseAndSpacing() {
        assertThat(SpendOrigin.of(txn(merchant = "  CAFE   Noir "), mapOf("cafe noir" to 1L), emptyMap(), setOf("cafe noir"))).isEqualTo(CategoryOrigin.SHARED)
    }
}
