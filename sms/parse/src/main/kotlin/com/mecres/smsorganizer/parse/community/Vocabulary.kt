package com.mecres.smsorganizer.parse.community

/**
 * The words [TemplateMasker] may keep. Written by hand from general knowledge of how banks, shops, couriers,
 * operators and government services write texts; no message was copied. A word belongs here only when it is a common
 * word that says nothing about a person. Adding a word is a privacy decision: never add first names, surnames, place
 * names, street words or shop names (bank and wallet brands are the one exception, because the sender already names
 * the bank).
 */
internal object Vocabulary {
    /** Words that cannot be a name, so they may follow a name cue ("to your account", "dear customer"). */
    val NEVER_NAMES: Set<String> = words(
        """
        a an the your you yours our ours my me we us it its this that these those his her their them he she they
        is are was were be been being am has have had do does did done shall would should can could might must
        not no yes of in on at by for to from with without into onto via per as than then and or but if so also only
        just now today tomorrow yesterday same each every any all some more less most least other another
        account accounts a/c ac acct card cards credit debit bank wallet upi vpa imps neft rtgs atm pos branch
        customer customers user users member members cardholder holder sir madam valued dear subscriber client
        beneficiary payee merchant mobile number phone email address id ref reference txn transaction
        """
    )

    /** After these, the next words are treated as a possible name until a never-name word or a phrase end. */
    val NAME_CUES: Set<String> = words(
        """
        dear hi hello hey hii mr mrs ms miss mx dr prof shri sri smt kumari sir madam
        to from by at frm sender beneficiary payee name named for with
        """
    )

    /** Titles written with a dot ("Mr. Bill"): the dot does not end the name. */
    val TITLES: Set<String> = words("mr mrs ms mx dr prof shri sri smt st")

    val WORDS: Set<String> = NEVER_NAMES + NAME_CUES + words(
        """
        will may credited withdrawn withdrawal withdraw purchase purchased spent transaction transactions txn
        delivered dispatched shipped out arriving expected estimated subscription subscribe unsubscribe stop
        renew renewed premium policy emi loan due date amount minimum total outstanding statement generated
        about above after again against ago ahead already always among amount amounts anytime apply applied appointment approx
        around arrive arrived arriving ask asked assist available avail avl awaited away
        back bal balance balances based before begin below benefit best between bill billed billing bills block blocked
        book booked booking bookings both brand bring business buy
        call calls cancel cancelled canceled cancellation care carrier cash cashback category change changed charge
        charged charges check checked cheque choose claim claimed clear cleared click close closed closing code codes
        collect collected come complete completed confirm confirmation confirmed connect connection contact continue
        convenience cost courier cr created current currently cut
        daily data date dated day days deal deals debited deducted deduction delay delayed deliver delivered delivery
        deposit deposited details device dial did discount dispatched download dr due duty
        earn earned easy effective else emi enjoy ensure enter entered exceed exceeded expire expired expires expiry
        extra
        fail failed failure fee fees final first fixed flight following free fund funds further
        get gift go goods got grab great
        happy help helpline here hold home hours
        immediately important info information installment instalment instant insurance interest internet invalid
        invoice issue issued items
        join
        keep know kyc
        last late later limit limits line link linked list load loan login logged lost low
        made make maturity maximum message messages min mini minimum minutes miss missed mode month monthly months
        mpin
        need net new next night notice notification notified
        offer offers office ok once one online open opened order ordered orders otp outstanding over overdue own
        package paid parcel partial pass password pay payable paying payment payments pending period personal pick
        picked pin place placed plan plans please pls plz points policy premium press price prices process processed
        product products promo provide purchase purchased
        quote
        rate rates reach reached read ready receipt receive received recharge recharged redeem refund refunded
        regards register registered rejected related remaining reminder renew renewal renewed reply report request
        requested required reset return returned reversal reversed reward rewards rs
        safe sale save saved savings scan schedule scheduled secure security see sell send sending sent service
        services session set settle settled share shared shipped shipment shop shopping sign signed sim since sms
        soon spend spent start started statement status stop subject submit submitted success successful
        successfully summary support suspicious
        take tap tax team terms thank thanks thankyou there time times total track tracking transfer transferred
        travel trip try two type
        unable unauthorised unauthorized unblock under unless unpaid until update updated upgrade use used using
        valid validity value verification verify verified visit voucher
        wait want warm warning week weekly welcome well what when where which while win won
        """
    ) + words(
        // Units, currencies and short forms banks use. Bank and wallet brands: the sender already names them.
        """
        inr usd gbp eur aed sar qar omr kwd bhd jod egp tk bdt pkr npr lkr kes ngn ghs zar tzs ugx etb mzn thb idr
        myr php vnd try irr byn czk rub krw jpy cny cad aud brl mxn
        hrs mins sec kb mb gb
        hdfc icici sbi axis kotak idfc pnb baroda canara union indusind yes federal idbi rbl au uco
        paytm phonepe gpay bhim amazon pay hsbc barclays lloyds natwest santander monzo halifax chase citi
        wells fargo capital discover amex paypal venmo zelle
        """
    ) + words(
        // Common Hinglish words written in Latin letters in Indian bank and service texts.
        "aapka aapke aapki apna apne hai hain ka ke ki ko se par mein me kiya gaya gayi hua hui raashi rashi khata"
    )

    private fun words(s: String): Set<String> = s.split(Regex("\\s+")).filter { it.isNotBlank() }.map { it.lowercase() }.toHashSet()
}
