package com.mecres.smsorganizer.finance

import com.mecres.smsorganizer.model.CategoryOrigin

/**
 * Where a payment's category came from, for the handshake mark, in the same order [Categorizer] decides it: the
 * user's own choice (for the merchant, or for that one payment) first, then the community's list. Pure and immutable.
 *
 * [choices] are the user's merchant and payment choices, [shared] the community list, [sharedByUser] the merchant
 * names and ids this phone shared with the community.
 */
object SpendOrigin {
    fun of(t: Txn, choices: Map<String, Long>, shared: Map<String, Long>, sharedByUser: Set<String>): CategoryOrigin =
        of(t, Categorizer(choices), shared, sharedByUser)

    /** [choices] reads the user's choices the way the shown category does: any spelling of the vendor counts. */
    fun of(t: Txn, choices: Categorizer, shared: Map<String, Long>, sharedByUser: Set<String>): CategoryOrigin {
        if (t.direction != Direction.OUT) return CategoryOrigin.NONE
        val merchant = Categorizer.merchantKey(t)
        val upi = t.upiId?.trim()?.lowercase()
        val own = choices.userChoice(t) != null || t.categoryId != null
        if (own) return if (merchant in sharedByUser || upi in sharedByUser) CategoryOrigin.SHARED else CategoryOrigin.NONE
        val fromCommunity = (merchant != null && shared.containsKey(merchant)) || (upi != null && shared.containsKey(upi))
        return if (fromCommunity) CategoryOrigin.COMMUNITY else CategoryOrigin.NONE
    }
}
