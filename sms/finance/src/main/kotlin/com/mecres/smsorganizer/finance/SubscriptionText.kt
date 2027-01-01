package com.mecres.smsorganizer.finance

import com.mecres.core.common.Money
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** What one text says about a recurring payment. */
enum class NoticeKind { CHARGE, UPCOMING, CANCELLED }

data class SubNotice(
    /** [VendorKey] of the vendor. */
    val vendor: String,
    val name: String,
    val money: Money?,
    val kind: NoticeKind,
    val atMillis: Long,
    /** The day the text says the next payment is, if it says one. */
    val dueDay: Long? = null,
    /** The text speaks of autopay, renewal, a plan and the like. */
    val recurring: Boolean = false,
    /** The vendor sells mostly subscriptions, so one charge is enough. */
    val subscriptionBrand: Boolean = false,
    val yearly: Boolean = false,
    val sender: String = "",
    val body: String = "",
)

/**
 * Reads recurring payments out of a text in any country: it needs no bank list and no rule pack, only a vendor (a
 * known brand, or a name next to recurring wording), an amount, and words that say money moved or will move. Strict on
 * purpose: an offer, a loan instalment or a text it cannot read gives nothing. Pure and stateless, so thread-safe.
 */
object SubscriptionText {
    /** Longer texts are cut, so a hostile one cannot make matching slow. */
    private const val MAX_BODY = 600

    fun read(sender: String, fullBody: String, atMillis: Long, home: String, zone: ZoneId): SubNotice? {
        val body = fullBody.take(MAX_BODY)
        if (body.none(Char::isDigit) && !CANCELLED.containsMatchIn(body)) return null
        if (EXCLUDED.containsMatchIn(body) || OFFER.containsMatchIn(body) || FAILED.containsMatchIn(body)) return null
        val recurring = RECURRING.containsMatchIn(body)
        val brand = brandIn(body)
        // Without recurring wording a shop is read only to see whether the same charge keeps coming back.
        val name = brand?.first ?: namedVendor(body, if (recurring) NAMED else PAID_TO) ?: return null
        val vendor = VendorKey.name(name) ?: return null
        val money = amount(body, home)
        val yearly = YEARLY.containsMatchIn(body)
        fun notice(kind: NoticeKind, due: Long? = null) =
            SubNotice(vendor, name, money, kind, atMillis, due, recurring, brand?.second == true, yearly, sender, body)

        if (CANCELLED.containsMatchIn(body)) return if (recurring || brand?.second == true) notice(NoticeKind.CANCELLED) else null
        if (money == null || money.isZero) return null
        val upcoming = UPCOMING.containsMatchIn(body)
        if (upcoming && (recurring || brand?.second == true)) {
            return notice(NoticeKind.UPCOMING, date(body, atMillis, home, zone, money.currency))
        }
        if (!upcoming && CHARGED.containsMatchIn(body)) return notice(NoticeKind.CHARGE)
        return null
    }

    // ---- amounts ----

    private val SYMBOLS = mapOf(
        "₹" to "INR", "rs" to "INR", "rs." to "INR", "£" to "GBP", "€" to "EUR", "r$" to "BRL", "c$" to "CAD", "ca$" to "CAD",
        "a$" to "AUD", "au$" to "AUD", "nz$" to "NZD", "s$" to "SGD", "hk$" to "HKD", "us$" to "USD", "mx$" to "MXN",
        "円" to "JPY", "元" to "CNY", "₩" to "KRW", "원" to "KRW", "zł" to "PLN", "₺" to "TRY", "tl" to "TRY", "rp" to "IDR",
        "rm" to "MYR", "₱" to "PHP", "฿" to "THB", "₫" to "VND", "₦" to "NGN", "ksh" to "KES", "৳" to "BDT", "₽" to "RUB",
        "руб" to "RUB", "₪" to "ILS", "fr." to "CHF", "dhs" to "AED", "sr" to "SAR", "r" to "ZAR",
    )
    private val CODES = listOf(
        "INR", "USD", "GBP", "EUR", "AED", "SAR", "QAR", "KWD", "BHD", "OMR", "CAD", "AUD", "NZD", "SGD", "HKD", "JPY", "CNY",
        "KRW", "CHF", "SEK", "NOK", "DKK", "ISK", "PLN", "CZK", "HUF", "RON", "TRY", "IDR", "MYR", "PHP", "THB", "VND", "NGN",
        "KES", "ZAR", "EGP", "PKR", "BDT", "LKR", "NPR", "BRL", "MXN", "ARS", "CLP", "COP", "PEN", "RUB", "UAH", "ILS", "TWD",
    )
    private val DOLLAR = setOf("USD", "CAD", "AUD", "NZD", "SGD", "HKD", "MXN", "ARS", "CLP", "COP", "TWD")
    private val KRONE = setOf("SEK", "NOK", "DKK", "ISK")
    private val MARK = (CODES + SYMBOLS.keys + listOf("$", "¥", "kr")).sortedByDescending { it.length }
        .joinToString("|") { Regex.escape(it) }
    private const val NUMBER = """\d{1,3}(?:[.,  ']\d{2,3})*(?:[.,]\d{1,2})?(?!\d)|\d+(?:[.,]\d{1,2})?"""
    private val BEFORE = Regex("""(?<![\p{L}\p{N}])($MARK)\s?($NUMBER)""", RegexOption.IGNORE_CASE)
    private val AFTER = Regex("""(?<![\p{N}.,])($NUMBER)\s?($MARK)(?![\p{L}])""", RegexOption.IGNORE_CASE)
    /** A balance or limit is not what was paid. */
    private val NOT_PAID = Regex("""(?i)(?:bal(?:ance)?|limit|saldo|solde|available|avbl|avl|cashback|save|off)\W{0,12}$""")

    /** The first amount in [body] that is not a balance or a limit. */
    fun amount(body: String, home: String): Money? {
        val local = runCatching { java.util.Currency.getInstance(Locale.Builder().setRegion(home).build()).currencyCode }.getOrDefault("USD")
        val found = (BEFORE.findAll(body).map { Triple(it.range.first, it.groupValues[1], it.groupValues[2]) } +
            AFTER.findAll(body).map { Triple(it.range.first, it.groupValues[2], it.groupValues[1]) }).sortedBy { it.first }
        for ((start, mark, number) in found) {
            if (NOT_PAID.containsMatchIn(body.substring(0, start))) continue
            val m = mark.lowercase()
            // Short words are only currencies when written as banks write them ("R", "SR", not the word "r").
            if (m in setOf("r", "sr", "rm", "rp", "tl") && mark == m) continue
            val code = when {
                m == "$" -> if (local in DOLLAR) local else "USD"
                m == "¥" -> if (local == "CNY") "CNY" else "JPY"
                m == "kr" -> if (local in KRONE) local else "SEK"
                else -> SYMBOLS[m] ?: m.uppercase()
            }
            parse(number, code)?.let { return it }
        }
        return null
    }

    /** "1,299.00", "1.299,00", "1 299" and "1,23,456": the last separator before one or two digits is the decimal point. */
    private fun parse(number: String, currency: String): Money? {
        val decimal = number.indexOfLast { it == '.' || it == ',' }.takeIf { it >= 0 && number.length - it - 1 in 1..2 }
        val whole = (if (decimal == null) number else number.substring(0, decimal)).filter(Char::isDigit)
        if (whole.isEmpty() || whole.length > 12) return null
        val text = if (decimal == null) whole else "$whole.${number.substring(decimal + 1)}"
        return runCatching { Money.fromDecimal(text, currency) }.getOrNull()
    }

    // ---- vendors ----

    /** Vendors that sell mostly subscriptions: name as shown to the words that name it. */
    private val SUBSCRIPTION_BRANDS = listOf(
        "Netflix", "Spotify", "Disney+", "Hotstar", "Amazon Prime", "Prime Video", "YouTube Premium", "YouTube Music",
        "Apple Music", "Apple TV", "iCloud", "Google One", "Google Play Pass", "Audible", "Kindle Unlimited", "HBO Max", "Hulu",
        "Paramount+", "Peacock", "Crunchyroll", "SonyLIV", "Sony LIV", "ZEE5", "JioSaavn", "Gaana", "Wynk", "Deezer", "Tidal",
        "DAZN", "Sky Sports", "NOW TV", "Canal+", "Globoplay", "Viu", "iQIYI", "WeTV", "Shahid", "OSN+", "Starzplay", "Showmax",
        "U-NEXT", "Abema", "Wavve", "Tving", "Coupang Play", "Yandex Plus", "Kinopoisk", "Okko", "Adobe", "Microsoft 365",
        "Office 365", "Dropbox", "OneDrive", "Canva", "ChatGPT", "OpenAI", "Claude Pro", "Anthropic", "GitHub", "Notion",
        "Zoom", "Slack", "LinkedIn Premium", "Duolingo", "Headspace", "Calm", "Strava", "Fitbit Premium", "Peloton",
        "Xbox Game Pass", "PlayStation Plus", "Nintendo Switch Online", "Patreon", "Twitch", "Tinder", "Bumble", "NordVPN",
        "ExpressVPN", "Surfshark", "McAfee", "Norton", "Kaspersky", "Times Prime", "Cult.fit", "cultfit",
    )
    /** Vendors that also sell one-off things, so a charge alone does not make a subscription. */
    private val OTHER_BRANDS = listOf(
        "Amazon", "Apple", "Google", "Microsoft", "Uber", "Swiggy", "Zomato", "Flipkart", "Walmart", "Airtel", "Jio",
        "Vodafone", "Sony", "PlayStation", "Xbox", "Nintendo", "YouTube",
    )
    private fun wordRegex(name: String) =
        Regex("""(?<![\p{L}\p{N}])${Regex.escape(name).replace(" ", "\\E\\s?\\Q")}(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
    private val BRAND_PATTERNS = (SUBSCRIPTION_BRANDS.map { Triple(it, true, wordRegex(it)) } + OTHER_BRANDS.map { Triple(it, false, wordRegex(it)) })
        .sortedByDescending { it.first.length }

    private fun brandIn(body: String): Pair<String, Boolean>? =
        BRAND_PATTERNS.firstOrNull { it.third.containsMatchIn(body) }?.let { it.first to it.second }

    private const val NAME = """(\p{Lu}[\p{L}\p{N}&+'.-]{1,30}(?: \p{Lu}[\p{L}\p{N}&+'.-]{0,20}){0,2})"""
    private val NAMED = listOf(
        Regex("""(?:[Yy]our|[Tt]u|[Vv]otre|[Dd]ein|[Ii]hr|[Ss]ua|[Ii]l tuo) $NAME (?:[Ss]ubscription|[Mm]embership|[Pp]lan\b|[Aa]bo\b|[Aa]bonnement)"""),
        Regex("""(?:[Ss]ubscription|[Mm]embership|[Ss]uscripci[oó]n|[Aa]bonnement|[Aa]ssinatura|[Aa]bbonamento|[Aa]bonnement|Abo) (?:to|for|of|de|da|do|à|a|bei|di|van) $NAME"""),
        Regex("""(?:[Ff]or|[Tt]owards|[Tt]o|[Aa]t|[Dd]e|[Ff]ür|[Pp]our|[Pp]er|[Cc]hez|[Vv]oor|[Pp]ara) $NAME"""),
    )
    private val PAID_TO = listOf(Regex("""(?:\b[Aa]t|\b[Tt]o) $NAME"""))
    private val NOT_NAMES = setOf(
        "your", "the", "a", "an", "rs", "inr", "usd", "eur", "gbp", "autopay", "auto", "payment", "subscription", "card",
        "account", "bank", "credit", "debit", "upi", "mandate", "jan", "feb", "mar", "apr", "may", "jun", "jul", "aug",
        "sep", "oct", "nov", "dec", "more", "details", "help", "info", "our", "this",
    )

    private fun namedVendor(body: String, patterns: List<Regex>): String? = patterns.asSequence()
        .flatMap { p -> p.findAll(body).map { it.groupValues[1].trim('.', '\'', '-', ' ') } }
        .firstOrNull { n -> n.isNotEmpty() && n.substringBefore(' ').lowercase() !in NOT_NAMES }

    // ---- wording ----

    private fun words(vararg parts: String) = Regex(parts.joinToString("|"), RegexOption.IGNORE_CASE)

    private val RECURRING = words(
        """auto[- ]?pay""", """auto[- ]?debit""", """\be-?mandate\b""", """\bmandate\b""", """standing (?:instruction|order)""", """direct debit""",
        """subscri""", """membership""", """\brenew""", """recurring""", """\bmonthly\b""", """\bannual(?:ly)?\b""", """\byearly\b""", """per (?:month|year)""",
        """suscripci""", """domiciliaci""", """renovaci""", """se renov""", """\babonnement""", """prélèvement""", """renouvel""",
        """\babo\b""", """lastschrift""", """verlänger""", """assinatura""", """débito automático""", """\brenova""", """abbonamento""",
        """rinnov""", """incasso""", """verleng""", """subskrypcj""", """abonament""", """abonelik""", """otomatik ödeme""", """langganan""",
        """autodebet""", """подписк""", """автоплат""", """автопродл""", """सदस्यता""", """ऑटोपे""", """اشتراك""", """サブスク""", """定期""",
        """自動更新""", """订阅""", """訂閱""", """自动续""", """连续包""", """구독""", """자동\s?결제""", """สมาชิก""", """đăng ký gói""",
    )
    private val UPCOMING = words(
        """will (?:be )?(?:debit|deduct|charg|renew|bill|auto)""", """\bis due\b""", """\bdue on\b""", """renews? (?:on|in)""", """scheduled""",
        """upcoming""", """expir""", """next (?:payment|billing|charge|renewal)""", """se (?:renovará|cargará|cobrará)""", """serás? cobrad""",
        """sera (?:prélevé|débité|renouvelé)""", """wird .{0,40}(?:abgebucht|verlängert|eingezogen)""", """será (?:debitad|cobrad|renovad)""",
        """sarà addebitat""", """si rinnover""", """wordt .{0,40}(?:afgeschreven|verlengd)""", """будет (?:списан|продл)""",
        """debit होगा""", """सيتم""", """سيتم""", """引き落とし予定""", """更新予定""", """即将扣""", """결제 예정""",
    )
    private val CHARGED = words(
        """debited""", """deducted""", """\bcharged\b""", """\bspent\b""", """\bpaid\b""", """payment of""", """payment .{0,40}(?:successful|received|processed|made)""",
        """purchase""", """renewed""", """\bdebit\b""", """\btxn\b""", """transaction""", """cargad""", """cobrad""", """pagad""", """prélevé""", """débité""",
        """payé""", """abgebucht""", """bezahlt""", """debitad""", """pago\b""", """addebitat""", """pagat""", """afgeschreven""", """betaald""",
        """pobran""", """zapłac""", """ödendi""", """çekildi""", """dibayar""", """списан""", """оплачен""", """भुगतान""", """خصم""", """دفع""",
        """支払""", """引き落とし""", """已扣""", """支付""", """결제""", """ชำระ""", """thanh toán""",
    )
    private val CANCELLED = words(
        """cancel(?:led|ed)""", """unsubscribed""", """mandate .{0,30}(?:revoked|stopped)""", """cancelad""", """résilié""", """annulé""", """gekündigt""",
        """storniert""", """annullat""", """opgezegd""", """отмен""", """解約""", """已取消""", """해지""",
    )
    private val EXCLUDED = words(
        """\bemi\b""", """\bloan\b""", """\brent\b""", """insurance""", """\bpolicy\b""", """\bsip\b""", """mutual fund""", """\botp\b""", """one[- ]time""",
        """credit ?card (?:bill|statement)""", """préstamo""", """\bprêt\b""", """darlehen""", """kredit""", """empréstimo""", """mutuo""", """seguro""",
        """assurance""", """versicherung""", """कर्ज""", """ऋण""",
    )
    private val OFFER = words(
        """\boffer\b""", """% ?off\b""", """subscribe (?:now|today)""", """\bwin\b""", """free trial""", """try .{0,20}free""", """just (?:rs|₹|\$|£|€)""",
        """starting (?:at|from)""", """click (?:here|to)""", """recharge (?:now|with)""", """suscríbete""", """abonnez""", """jetzt abonnieren""", """assine já""",
    )
    private val FAILED = words("""declined""", """\bfailed\b""", """unsuccessful""", """insufficient""", """rechazad""", """refusé""", """fehlgeschlagen""", """recusad""", """refund""", """reversed""")
    private val YEARLY = words("""\bannual""", """yearly""", """per year""", """/ ?(?:yr|year)\b""", """\banual""", """annuel""", """jährlich""", """jahresabo""", """annuale""", """jaarlijks""", """年間""", """年额""", """연간""")

    // ---- dates ----

    private val ISO = Regex("""\b(20\d\d)-(\d{1,2})-(\d{1,2})\b""")
    private val NUMERIC = Regex("""(?<![\d/.-])(\d{1,2})[/.-](\d{1,2})[/.-](\d{4}|\d{2})(?![\d])""")
    private val MONTHS: Map<String, Int> by lazy {
        val map = HashMap<String, Int>()
        for (tag in listOf("en", "es", "fr", "de", "pt", "it", "nl", "pl", "tr", "id", "ru", "hi")) {
            val locale = Locale.forLanguageTag(tag)
            for (m in java.time.Month.entries) for (style in listOf(TextStyle.FULL, TextStyle.SHORT)) {
                val n = m.getDisplayName(style, locale).lowercase(locale).trimEnd('.')
                if (n.length >= 3) map.putIfAbsent(n, m.value)
            }
        }
        listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec").forEachIndexed { i, n -> map[n] = i + 1 }
        map["sept"] = 9
        map
    }
    private val DAY_MONTH = Regex("""(?<!\d)(\d{1,2})(?:st|nd|rd|th|er|\.)?[ -](?:de )?(\p{L}{3,12})\.?(?:[ -,]+(?:de )?(\d{4}|\d{2}(?!\d)))?""")
    private val MONTH_DAY = Regex("""(?<!\p{L})(\p{L}{3,12})\.? (\d{1,2})(?:st|nd|rd|th)?(?!\d)(?:,? ?(\d{4}))?""")

    /** The first date in [body] that is today or later (seen from when the text arrived), within 400 days. */
    fun date(body: String, atMillis: Long, home: String, zone: ZoneId, currency: String = "USD"): Long? {
        val from = Instant.ofEpochMilli(atMillis).atZone(zone).toLocalDate()
        fun of(day: Int, month: Int, year: Int?): LocalDate? {
            val y = year?.let { if (it < 100) 2000 + it else it }
            val d = runCatching { LocalDate.of(y ?: from.year, month, day) }.getOrNull() ?: return null
            return if (y == null && d.isBefore(from)) d.plusYears(1) else d
        }
        val found = ArrayList<Pair<Int, LocalDate>>()
        fun add(at: Int, d: LocalDate?) { if (d != null && !d.isBefore(from) && d.isBefore(from.plusDays(400))) found.add(at to d) }
        for (m in ISO.findAll(body)) add(m.range.first, of(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt()))
        for (m in NUMERIC.findAll(body)) {
            val a = m.groupValues[1].toInt()
            val b = m.groupValues[2].toInt()
            // Month first is American: a rupee or euro text on a US phone still writes the day first.
            val monthFirst = home == "US" && currency == "USD" && a <= 12
            add(m.range.first, of(if (monthFirst) b else a, if (monthFirst) a else b, m.groupValues[3].toInt()))
        }
        for (m in DAY_MONTH.findAll(body)) MONTHS[m.groupValues[2].lowercase()]?.let { add(m.range.first, of(m.groupValues[1].toInt(), it, m.groupValues[3].toIntOrNull())) }
        for (m in MONTH_DAY.findAll(body)) MONTHS[m.groupValues[1].lowercase()]?.let { add(m.range.first, of(m.groupValues[2].toInt(), it, m.groupValues[3].toIntOrNull())) }
        // East Asian order: 1月4日, 1월 4일.
        for (m in Regex("""(\d{1,2})\s?[月월]\s?(\d{1,2})\s?[日일]""").findAll(body)) add(m.range.first, of(m.groupValues[2].toInt(), m.groupValues[1].toInt(), null))
        return found.minByOrNull { it.first }?.second?.toEpochDay()
    }
}
