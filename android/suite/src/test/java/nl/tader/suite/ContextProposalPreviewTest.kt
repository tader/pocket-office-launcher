package nl.tader.suite

import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class ContextProposalPreviewTest {
    @Test fun calendarPreviewIncludesExactDestinationAndTime() {
        val preview = JSONObject("""{"operation":"calendar.events.create","sourceId":"source-1","calendarId":"calendar-1","event":{"title":"Planning","start":{"dateTime":"2026-12-01T10:00:00+01:00","timeZone":"Europe/Amsterdam"},"end":{"dateTime":"2026-12-01T11:00:00+01:00","timeZone":"Europe/Amsterdam"},"location":"Room A","description":"Discuss scope"}}""")
        val text = contextProposalPreview(preview)
        for (value in listOf("source-1", "calendar-1", "Planning", "2026-12-01T10:00:00+01:00", "2026-12-01T11:00:00+01:00", "Europe/Amsterdam", "Room A", "Discuss scope")) assertTrue(value, text.contains(value))
    }

    @Test fun chatAndEmailPreviewShowTargetsAndText() {
        val chat = JSONObject("""{"operation":"messaging.messages.send","conversationTitle":"Team","destination":"channel-1","threadId":"thread-1","replyToId":"message-1","text":"Hello"}""")
        val email = JSONObject("""{"operation":"email.messages.reply","accountId":"account-1","messageId":"mail-1","recipients":[{"address":"person@example.invalid"}],"subject":"Subject","text":"Reply"}""")
        val chatText = contextProposalPreview(chat); val emailText = contextProposalPreview(email)
        for (value in listOf("Team", "channel-1", "thread-1", "message-1", "Hello")) assertTrue(value, chatText.contains(value))
        for (value in listOf("account-1", "mail-1", "person@example.invalid", "Subject", "Reply")) assertTrue(value, emailText.contains(value))
    }
    @Test fun documentPreviewDistinguishesEmptyAndLiteralText() {
        val word = contextProposalPreview(JSONObject("""{"operation":"word.replace","documentTitle":"Doc","before":"(leeg)","after":""}"""))
        val sheet = contextProposalPreview(JSONObject("""{"operation":"sheet.update","documentTitle":"Table","changes":[{"cell":"A1","before":"","after":"(leeg)"},{"cell":"B2","before":"=1+2","after":"=3+4"}]}"""))
        for (value in listOf("Doc", "\"(leeg)\"", "\"\"")) assertTrue(value, word.contains(value))
        for (value in listOf("Table", "A1", "B2", "\"\"", "\"(leeg)\"", "=1+2", "=3+4")) assertTrue(value, sheet.contains(value))
    }
}
