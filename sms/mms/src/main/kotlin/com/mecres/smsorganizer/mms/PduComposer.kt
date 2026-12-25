package com.mecres.smsorganizer.mms

import java.io.ByteArrayOutputStream

object PduComposer {
    private const val VERSION_1_2 = 0x92
    private const val RELATED = 0x33
    private const val SMIL_ID = "<smil>"

    /** multipart/related with a generated SMIL first. Part names must be our own, never a sender's. */
    fun compose(request: SendReq): ByteArray {
        val out = ByteArrayOutputStream()
        header(out, Type.SEND_REQ, request.transactionId)
        out.write(Field.FROM); out.write(1); out.write(0x81) // the network inserts our number
        for (to in request.to) { out.write(Field.TO); text(out, "$to/TYPE=PLMN") }
        val type = ByteArrayOutputStream().apply {
            write(RELATED or 0x80)
            write(0x89); text(this, "application/smil")
            write(0x8A); text(this, SMIL_ID)
        }
        out.write(Field.CONTENT_TYPE); lengthPrefixed(out, type.toByteArray())
        val smil = MmsPart("application/smil", smil(request.parts).toByteArray(), name = "smil.xml", contentId = SMIL_ID)
        val parts = listOf(smil) + request.parts
        uintvar(out, parts.size)
        for (part in parts) part(out, part)
        return out.toByteArray()
    }

    fun acknowledge(transactionId: String): ByteArray =
        ByteArrayOutputStream().also { header(it, Type.ACKNOWLEDGE_IND, transactionId) }.toByteArray()

    private fun header(out: ByteArrayOutputStream, type: Int, transactionId: String) {
        out.write(Field.MESSAGE_TYPE); out.write(type)
        out.write(Field.TRANSACTION_ID); text(out, transactionId)
        out.write(Field.VERSION); out.write(VERSION_1_2)
    }

    private fun part(out: ByteArrayOutputStream, part: MmsPart) {
        val name = requireNotNull(part.name) { "outgoing parts are named" }
        val type = ByteArrayOutputStream().apply {
            val code = CONTENT_TYPES.entries.firstOrNull { it.value == part.contentType }?.key
            if (code != null) write(code or 0x80) else text(this, part.contentType)
            write(0x85); text(this, name)
            if (part.charset != null) { write(0x81); write(part.charset or 0x80) }
        }
        val headers = ByteArrayOutputStream()
        lengthPrefixed(headers, type.toByteArray())
        headers.write(0xC0); headers.write('"'.code); text(headers, part.contentId ?: "<$name>")
        headers.write(0x8E); text(headers, name)
        uintvar(out, headers.size())
        uintvar(out, part.data.size)
        out.write(headers.toByteArray())
        out.write(part.data)
    }

    private fun smil(parts: List<MmsPart>): String = buildString {
        append("<smil><head><layout><root-layout/><region id=\"Image\" fit=\"meet\"/><region id=\"Text\"/></layout></head><body><par dur=\"5000ms\">")
        for (part in parts) {
            when {
                part.contentType.startsWith("video/") -> append("<video src=\"${part.name}\" region=\"Image\"/>")
                part.contentType.startsWith("audio/") -> append("<audio src=\"${part.name}\"/>")
                part.contentType.startsWith("image/") -> append("<img src=\"${part.name}\" region=\"Image\"/>")
                else -> append("<text src=\"${part.name}\" region=\"Text\"/>")
            }
        }
        append("</par></body></smil>")
    }

    private fun text(out: ByteArrayOutputStream, value: String) {
        val bytes = value.filterNot { it.code == 0 }.toByteArray()
        if (bytes.isNotEmpty() && bytes[0] < 0) out.write(0x7F)
        out.write(bytes)
        out.write(0)
    }

    private fun lengthPrefixed(out: ByteArrayOutputStream, value: ByteArray) {
        if (value.size < 31) out.write(value.size) else { out.write(31); uintvar(out, value.size) }
        out.write(value)
    }

    private fun uintvar(out: ByteArrayOutputStream, value: Int) {
        var shift = 28
        while (shift > 0 && value ushr shift == 0) shift -= 7
        while (shift > 0) { out.write(((value ushr shift) and 0x7F) or 0x80); shift -= 7 }
        out.write(value and 0x7F)
    }
}
