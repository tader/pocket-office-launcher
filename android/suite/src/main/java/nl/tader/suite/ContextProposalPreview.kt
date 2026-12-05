package nl.tader.suite

import org.json.JSONObject
import nl.tader.toolkit.UiStyle

/** Format every action field the device is asked to approve. */
internal fun contextProposalPreview(preview: JSONObject): String {
    fun field(value: JSONObject, key: String): String = if (value.isNull(key)) "" else value.optString(key, "")
    fun row(label: String, value: String): String = if (value.isBlank()) "" else "$label: $value"
    fun time(value: JSONObject?): String {
        if (value == null) return ""
        return listOf(field(value, "date"), field(value, "dateTime"), field(value, "timeZone")).filter { it.isNotBlank() }.joinToString(" · ")
    }
    val lines = when (field(preview, "operation")) {
        "word.replace" -> listOf(UiStyle.label("Replace Word text","Word-tekst vervangen"), row("Document", field(preview, "documentTitle")), UiStyle.label("Before: ","Oud: ") + JSONObject.quote(field(preview, "before")), UiStyle.label("After: ","Nieuw: ") + JSONObject.quote(field(preview, "after")))
        "sheet.update" -> {
            val changes = preview.optJSONArray("changes")
            val rows = if (changes == null) emptyList() else (0 until changes.length()).mapNotNull { changes.optJSONObject(it) }.map {
                val before = JSONObject.quote(field(it, "before")); val after = JSONObject.quote(field(it, "after"))
                "${field(it, "cell")}: $before → $after"
            }
            listOf(UiStyle.label("Update Sheet cells","Sheet-cellen wijzigen"), row(UiStyle.label("Sheet","Werkblad"), field(preview, "documentTitle"))) + rows
        }
        "calendar.events.create" -> {
            val event = preview.optJSONObject("event") ?: JSONObject()
            listOf("Agenda-item maken", row("Agenda", field(preview, "calendarId")), row("Bron", field(preview, "sourceId")), row("Titel", field(event, "title")), row("Begin", time(event.optJSONObject("start"))), row("Einde", time(event.optJSONObject("end"))), row("Locatie", field(event, "location")), row("Omschrijving", field(event, "description")))
        }
        "messaging.messages.send" -> listOf("Chatantwoord", row("Gesprek", field(preview, "conversationTitle")), row("Bestemming", field(preview, "destination")), row("Thread", field(preview, "threadId")), row("Antwoord op", field(preview, "replyToId")), row("Bericht", field(preview, "messageId")), row("Afzender", field(preview, "author")), row("Oorspronkelijk", field(preview, "originalText")), row("Tekst", field(preview, "text")))
        "email.messages.reply" -> {
            val recipients = preview.optJSONArray("recipients")
            val addresses = if (recipients == null) "" else (0 until recipients.length()).mapNotNull { recipients.optJSONObject(it) }.map { field(it, "address") }.filter { it.isNotBlank() }.joinToString(", ")
            listOf("E-mail beantwoorden", row("Account", field(preview, "accountId")), row("Bericht", field(preview, "messageId")), row("Aan", addresses), row("Onderwerp", field(preview, "subject")), row("Tekst", field(preview, "text")))
        }
        else -> return preview.toString(2)
    }
    return lines.filter { it.isNotBlank() }.joinToString("\n")
}
