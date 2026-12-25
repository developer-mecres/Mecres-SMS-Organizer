package com.mecres.smsorganizer.parse

/** What a text is about, judged from its words. */
enum class Intent { TRANSACTIONAL, PROMOTIONAL, UNCLEAR }

data class IntentScore(val transactional: Int, val promotional: Int, val aboutMoney: Boolean) {
    /** A tie goes to transactional: a hidden payment or approval costs more than one visible advert. */
    val intent: Intent get() = when {
        promotional > transactional -> Intent.PROMOTIONAL
        transactional > 0 -> Intent.TRANSACTIONAL
        else -> Intent.UNCLEAR
    }
}

/**
 * Tells an event about the user (approval, payment, security, order, appointment) from marketing and fundraising.
 *
 * The same sender sends both, so the sender never decides. An opt-out line ("Reply STOP") never decides either: US
 * rules put it on bank approvals and parcel updates too, so that footer is removed before the words are counted.
 * Each group of phrases counts once. Stateless, so any number of threads may use it. Every pattern has bounded
 * repeats, because anyone can send this phone any text.
 */
object IntentScorer {
    private val options = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)

    private enum class Event(val weight: Int, pattern: String) {
        /** Logins, fraud checks, passwords. */
        SECURITY(3,
                """\bnot you\?|\bdid(?:n['’]?t| not) (?:do this|request|recogni[sz]e)|\bif not (?:you|requested)\b|""" +
                """\bdid you (?:attempt|make|authori[sz]e)\b|\bdo you recogni[sz]e\b|\bfraud (?:alert|dept|department)\b|""" +
                """\bnew (?:device )?(?:login|sign-?in)\b|\b(?:login|registration) alert\b|\bverification (?:link|""" +
                """code)\b|\bvalidate your identity\b|\bverify your (?:account|identity|email|phone)\b|\b(?:signed|""" +
                """log) ?in(?:g)? (?:to|from) (?:a new|your)\b|\bvalidated your device\b|\b(?:password|ipin|pin|""" +
                """voicemail pin)\b.{0,40}\b(?:changed|reset|expire|updated|generated)|\bneeds your approval\b|""" +
                """\baccount confirmation request\b|\bsecurity set-?up\b|\bnew device is set up\b"""),
        /** A payment, refund or mandate that happened or will. */
        MONEY(3,
                """\bcharges? made\b|\b(?:payment|autopay|deposit|refund|invoice|txn|transaction|transfer|withdrawal|""" +
                """mandate)\b.{0,80}\b(?:received|processed|scheduled|posted|issued|returned|failed|declined|successful(?:ly)?|""" +
                """cancelled|canceled|credited|will debit)\b|\b(?:received|issued|processed) (?:your|a|the)? ?(?:autopay )?(?:payment|""" +
                """refund)\b|\b(?:credited|debited|deducted|withdrawn|recharged)\b|\breimburs(?:ed|ing) you\b|""" +
                """\b(?:txn|transaction) declined\b|\brefund is on the way\b|\bmandate set\b|\bpayment of\b.{0,60}\b(?:made|""" +
                """success)|\bhere['’]?s your invoice\b|\bcalculating your refund\b"""),
        /** Visits, interviews, pickups. */
        APPOINTMENT(3,
                """\byou have (?:an?|multiple|an upcoming) (?:upcoming )?(?:appts?|appointments?|video visit)\b|""" +
                """\b(?:appt|appointment|interview|inspection|visit|pick ?up|consultation)s?\b.{0,80}\b(?:confirm(?:ed)?|""" +
                """reminder|tomorrow|today|scheduled|reschedul\w+|on (?:mon|tue|wed|thu|fri|sat|sun))|\b(?:confirm|""" +
                """reschedule|reminder (?:for|about)|booking) (?:your |an? |the )?(?:[\w:-]+ ){0,4}(?:appt|appointment|""" +
                """interview|visit)\b|\bto confirm(?: all)? (?:reply|txt|text)\b|\be?check-?in for your visit\b|""" +
                """\bappointment reminder\b|\bhas an appointment\b|\byour (?:service provider|driver|technician)\b"""),
        /** Parcels and orders. */
        DELIVERY(3,
                """\bdelivered your\b|\bshould be delivered\b|\bhas been delivered\b|\bdeliver your shipment\b|""" +
                """\bin transit\b|\bdelivering (?:today|tomorrow)\b|\b(?:should arrive|arriving) (?:today|tomorrow)\b|""" +
                """\bstill arriving\b|\bout for delivery\b|\bexpect your\b.{0,60}\b(?:package|order|delivery)\b|""" +
                """\b(?:shipped|arrived)\. ?(?:track|view)\b|\b(?:package|parcel|order|shipment)\b.{0,60}\b(?:delivered|""" +
                """shipped|arriv\w+|received|dispatched|on (?:its|the|their) way|ready|confirmed)\b|\breceived your package\b|""" +
                """\bdispatched\b|\btrack your (?:delivery|order|package|request)\b"""),
        /** The state of an application, claim, request or account. */
        STATUS(3,
                """\bresolving your issue\b|\brequest cancelled\b|\bchange unsuccessful\b|\brequest is successfully\b|""" +
                """\bis still pending\b|\byour payment for\b.{0,80}\bcomplete\b|\bhas not been generated\b|\bregistration (?:is|""" +
                """of)\b.{0,40}\b(?:initiated|payments)\b|\bmandate is created\b|\bsubmit (?:your )?(?:documents|""" +
                """documentation)\b|\breviewing your\b|\bopened ticket\b|\binterview invitation\b|\breturn the item\b|""" +
                """\byour (?:[\w&.'’-]+ ){0,5}(?:application|claim|case|request|ticket|return|policy|plan|order|""" +
                """prescription|account|statement|grades?|e-?kyc)\b.{0,60}\b(?:approved|declined|denied|rejected|""" +
                """accepted|on hold|under review|received|registered|processed|complete[d]?|resolved|reviewed|""" +
                """updated|cancell?ed|assigned|activated|enabled|handled|unpaid|dormant|suspended|closed|reported|""" +
                """requires?)\b|\b(?:application|claim|request) (?:is|has been|was) (?:approved|on hold|declined|""" +
                """received|complete)|\b(?:finish|complete) reviewing your\b|\b(?:reviewed|details for|regarding|""" +
                """regarding your) (?:your )?(?:\w+ )?(?:claim|request|ticket)\b|\baction (?:needed|required)\b|""" +
                """\bclaim #|\btaken an action on your case\b|\bin your \w+ inbox\b|\bkyc is overdue\b|\bis dormant\b"""),
        /** Something is owed. */
        BILLING(3,
                """\b(?:past-?due|overdue (?:bill|balance|account)|balance due|amount due|payment (?:is )?due|""" +
                """debt collector|amount remaining after insurance|your (?:billing )?statement|pay your (?:[\w&.'’-]+ ){0,5}(?:bill|""" +
                """acct|account)|bill is ready|below (?:the )?minimum|have required amb|sms balance left|main-bal|""" +
                """last-call)\b"""),
        /** Alerts switched on or off. */
        ENROLMENT(3,
                """\byou(?:['’]re| are|['’]ve| have)(?: now| successfully)? (?:been )?(?:subscribed|signed up|""" +
                """enrolled|unsubscribed|opted (?:in|out)|agreed to receive)\b|\bthank(?:s| you) for (?:opting|""" +
                """enrolling|confirming)\b|\breply (?:yes|y|in)\b.{0,12}\b(?:to )?(?:confirm|agree|if)\b|\benrollment confirmed\b|""" +
                """\bwill now receive\b|\bwelcome to [\w' ]{1,30} alerts\b|\bthank you for choosing\b|\bmessages? from us at\b|""" +
                """\bmessage blocking is active\b"""),
        /** Prescriptions, attendance, travel, outages. */
        HEALTH_SCHOOL(3,
                """\b(?:over)?due for (?:an?|your|a routine) (?:\w+ ){0,3}(?:exam|visit|check-?up|cleaning|refill)\b|""" +
                """\bservice (?:interruption|was restored)\b|\bnetwork in your (?:area|neighborhood)\b|\b(?:your|""" +
                """new|the following|view) (?:rx|prescriptions?)\b|\brx\b|\brefills?\b|\bmarked absent\b|\bgrades:|""" +
                """\battendance update\b|\bstudent result\b|\bpower outage\b|\b(?:network|service|internet) outage\b|""" +
                """\btechnician\b|\ben route\b|\beta\b|\bpnr\b|\bprocess your return\b|\bstart your return\b|\bmake your return\b|""" +
                """\byour spot is saved\b"""),
        /** Names something the user holds. */
        ABOUT_YOU(2,
                """\byour (?:[\w&.'’-]+ ){0,4}(?:application|claim|a/c|account ending|acct|card ending|booking|""" +
                """reservation|itinerary|appointment|appt|insurance card|debit card)\b|\b(?:linked|added) to your\b"""),
        ;
        val regex = Regex(pattern, options)
    }

    private enum class Advert(val weight: Int, pattern: String) {
        /** Asks for a donation. */
        FUNDRAISING(4,
                """\b(?:donat(?:e|ion|ions|ing|or|ors)|sadaqah|zakat|qurbani|fundrais\w+|giving tuesday|(?:your|""" +
                """a|every|make a|make your|last) gift\b(?! card| from)|give (?:now|today|tonight|at)|(?:automate|""" +
                """automated) (?:your )?giving|matched dollar|chip in|time you give|rush \$|your (?:generous )?support\b(?! request|""" +
                """ team| ticket| agent| case)|your generosity|support (?:our|us)\b|raise \$)"""),
        /** Campaigns and causes. */
        ADVOCACY(3,
                """\b(?:urging congress|sign the petition|islamophobia|civil rights|annual (?:gala|banquet|report)|""" +
                """on the front lines|our community|advocacy|podcast|members? of congress|lawsuits? won|first amendment|""" +
                """religious freedom)\b"""),
        /** Prices, discounts, vouchers. */
        OFFER(3,
                """\b\d+ ?% off\b|\bshop (?:now|deals|by|new)\b|\b(?:flash|big|biggest|latest \w+) sale\b|\bsale is\b|""" +
                """\bsale\b.{0,30}\b(?:ends|today|now|on)\b|\bclearance\b|\bcoupon\b|\bpromo code\b|\bfree (?:shipping|""" +
                """delivery|trial|webinar|bootcamp|burger|gift)\b|\bmonths? free\b|\bgift cards?\b|\b(?:bulk|great|""" +
                """best|surprise|weekly) deals?\b|\bsave (?:big|up to|\$)|\blimited time\b|\bspecial pricing\b|""" +
                """\bexclusive (?:deal|offer|early)|\b(?:mystery|special|our|\$[\d.,]+[^.]{0,30}) offer\b|\boffer (?:ends|""" +
                """expires|is waiting)\b|\bbuy \d get \d\b|\bavail\b.{0,40}\b(?:offer|fiber|unlimited|now)\b|\bdiscover what['’]?s new\b|""" +
                """\brecharge with recommended\b|\bintroducing\b|\b(?:welcome )?voucher worth\b|\bdiscount\b|\bjust \$[\d.,]+/|""" +
                """\bnew (?:\w+ ){0,2}collection\b|\bearn (?:up to|rewards|\$)"""),
        /** Loans, insurance, courses and jobs nobody asked for. */
        SALES(3,
                """\bpersonal loan\b|\blifetime[- ]?free\b|\bcredit card (?:service|facility) (?:is )?available\b|""" +
                """\bpre-?approved\b|\b(?:policy|plan|cover|option)\b.{0,60}\b(?:at|for) \$?[\d.,]+(?: (?:a|per) month|""" +
                """ monthly)?\b|\bcover your vehicle\b|\bfull policy\b|\bcomplete vehicle policy\b|\bcompare quotes\b|""" +
                """\bsimplify your\b|\bstreamline your\b|\bwe miss(?:ed)? (?:you|seeing you)\b|\bcome back\b|\bstill (?:interested|""" +
                """looking)\b|\block in\b|\bplan from rs|\bsalary\b.{0,40}\bcontact\b|\bmin dep\b|\bwork from home\b|""" +
                """\bmax refund\b|\btax breaks\b|\bfile (?:now|your taxes|taxes)\b|\bvirtual recruiter\b|\bopen house\b|""" +
                """\binfo session\b|\bpay for college\b|\bcollege funding\b|\btax scholarship"""),
        /** Register, join, get started. */
        CALL_TO_ACTION(2,
                """\bget started\b|\blearn (?:more|how|the|a)\b|\bregister\b|\bsign up\b|\bsave your seat\b|\bseats? (?:are )?(?:open|""" +
                """almost)\b|\bjoin (?:us|me|live|the live|our|here|\w+ webinar)\b|\bwebinar\b|\blive (?:now|tonight|""" +
                """training)\b|\bbook now\b|\border now\b|\brecharge (?:now|today|kare)\b|\bdon['’]?t miss\b|\blast chance\b|""" +
                """\bact now\b|\binvite friends\b|\btap to find out\b|\bcheck out your exclusive\b|\bdiscover (?:our|""" +
                """new)\b|\bdownload (?:now|the app)\b|\bschedule (?:now|your)\b|\bbegin earning\b|\bsee how\b"""),
        ;
        val regex = Regex(pattern, options)
    }

    private val optOut = Regex(
                """\b(?:reply|text|txt)[ :]{0,2}['‘\"]?stop\b|\btextstop|\bopt[ -]?out\b|\bunsubscribe\b|\bstop to (?:end|""" +
                """unsubscribe|opt|cancel|stop|quit)|\bhelp or ?stop\b|\btxthelporstop\b|\bms?g ?&? ?(?:and )?data ?rates?\b""", options)
    private val footer = Regex(
                """(?:\b(?:reply|text|txt)[ :]{0,2}['‘\"]?(?:stop|help)\b|\btxthelporstop\b|\bstop to (?:end|unsubscribe|""" +
                """opt|cancel|stop|quit)\b|\bms?gs? ?(?:&|and) ?data ?rates?\b)[^\n]{0,120}""", options)
    private val link = Regex("""https?://|\bwww\.|\b(?:[a-z0-9-]{1,40}\.){1,3}[a-z]{2,10}/[a-z0-9]""", options)
    private val automatic = Regex(
                """\bdo not (?:reply|respond)\b|\bautomated message\b|\bthis is a (?:friendly )?reminder\b|\bto confirm(?: all)? (?:reply|""" +
                """txt)\b|\bwill never (?:call|ask)\b|\bmessage blocking\b""", options)
    /** "Mercury: ..." or "FreeMsg: TD Bank: ...". Case matters: people rarely open with a capitalised name and a colon. */
    private val brandPrefix = Regex("""^\s*(?:free ?msg:? ?)?[A-Z][\w.&'’ -]{1,30}:\s""")

    fun score(body: String): IntentScore {
        val text = footer.replace(body, " ")
        val events = Event.entries.filter { it.regex.containsMatchIn(text) }
        return IntentScore(events.sumOf { it.weight }, Advert.entries.filter { it.regex.containsMatchIn(text) }.sumOf { it.weight }, Event.MONEY in events)
    }

    fun hasOptOut(body: String): Boolean = optOut.containsMatchIn(body)

    /** Signs that a program wrote it. Without one, a text from a phone number is taken for a person's. */
    fun looksAutomatic(body: String): Boolean =
        optOut.containsMatchIn(body) || link.containsMatchIn(body) || automatic.containsMatchIn(body) || brandPrefix.containsMatchIn(body)
}
