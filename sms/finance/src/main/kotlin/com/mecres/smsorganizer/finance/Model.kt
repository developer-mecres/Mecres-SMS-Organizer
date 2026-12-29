package com.mecres.smsorganizer.finance

import com.mecres.core.common.Money

enum class Direction { IN, OUT }
enum class Owner { ME, PARTNER }

enum class AccountType(val isBank: Boolean = false, val isCredit: Boolean = false, val isRetirement: Boolean = false) {
    CHECKING(isBank = true), SAVINGS(isBank = true), CREDIT(isCredit = true), LOAN,
    RETIREMENT_401K(isRetirement = true), PF(isRetirement = true), GRATUITY(isRetirement = true),
    UK_PENSION(isRetirement = true), CA_RRSP(isRetirement = true), OTHER,
}

data class Account(
    val id: Long,
    val institution: String,
    val type: AccountType,
    val last4: String?,
    val currency: String,
    val country: String,
    val isJoint: Boolean = false,
    val owner: Owner = Owner.ME,
    val manual: Boolean = false,
)

data class BalanceSnapshot(val accountId: Long, val asOfMillis: Long, val available: Money?, val limitRemaining: Money?)

data class Txn(
    val id: Long,
    val accountId: Long,
    val postedAtMillis: Long,
    val money: Money,
    val direction: Direction,
    val merchantRaw: String? = null,
    val merchantDisplay: String? = null,
    val upiId: String? = null,
    val categoryId: Long? = null,
    val owner: Owner = Owner.ME,
    val isJointShared: Boolean = false,
    val dedupeKey: String? = null,
    /** Where [categoryId] came from, for the handshake mark; see [SpendOrigin]. */
    val categoryOrigin: com.mecres.smsorganizer.model.CategoryOrigin = com.mecres.smsorganizer.model.CategoryOrigin.NONE,
)
